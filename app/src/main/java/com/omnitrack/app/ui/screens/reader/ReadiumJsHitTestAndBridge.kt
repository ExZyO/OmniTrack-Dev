package com.omnitrack.app.ui.screens.reader

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import androidx.compose.ui.geometry.Offset
import com.omnitrack.app.data.reader.ReadiumParityLogic
import org.json.JSONObject
import org.json.JSONTokener

internal data class HighlightJsHit(
    val id: Long,
    val topAnchor: Offset?,
    val bottomY: Float?,
    val startTip: Offset? = null,
    val endTip: Offset? = null
)

internal fun cssRectToHostTopAndBottom(
    left: Double,
    top: Double,
    right: Double,
    bottom: Double,
    viewportWidth: Double,
    viewportHeight: Double,
    hostWidthPx: Float,
    hostHeightPx: Float
): Pair<Offset, Float>? {
    val topPair = ReadiumParityLogic.cssRectToHostAnchor(
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        hostWidthPx = hostWidthPx,
        hostHeightPx = hostHeightPx
    ) ?: return null
    val bottomCss = bottom.coerceIn(0.0, viewportHeight)
    val bottomPx = (bottomCss / viewportHeight * hostHeightPx).toFloat()
    return Offset(topPair.first, topPair.second) to bottomPx
}

internal suspend fun hitTestHighlightInJs(
    controller: ReadiumReaderController,
    tapXHostPx: Float,
    tapYHostPx: Float,
    hostWidthPx: Float,
    hostHeightPx: Float,
    tinyOnly: Boolean
): HighlightJsHit? {
    if (hostWidthPx <= 0f || hostHeightPx <= 0f) return null
    val fx = (tapXHostPx / hostWidthPx).coerceIn(0f, 1f)
    val fy = (tapYHostPx / hostHeightPx).coerceIn(0f, 1f)
    val raw = controller.evaluateJs(
        "(function(){" +
        "var vw=window.innerWidth||0,vh=window.innerHeight||0;" +
        "if(vw<=0||vh<=0)return '';" +
        "var x=$fx*vw,y=$fy*vh;" +
        "var els=document.querySelectorAll('.ot-hl-box[data-ot-hl-id]');" +
        "var exact=[],lineGap=[],tiny=[],byDec={};" +
        "for(var i=0;i<els.length;i++){" +
        "var el=els[i];var r=el.getBoundingClientRect();" +
        "if(r.width<=0||r.height<=0)continue;" +
        "var id=parseInt(el.getAttribute('data-ot-hl-id')||'0',10);" +
        "if(!id)continue;" +
        "var decId=el.getAttribute('data-ot-dec-id')||('hl-'+id);" +
        "var len=parseInt(el.getAttribute('data-ot-hl-len')||'999999',10);" +
        "var note=parseInt(el.getAttribute('data-ot-hl-note')||'0',10);" +
        "var isTiny=(el.getAttribute('data-ot-hl-tiny')==='1')||r.width<20;" +
        "var hitExact=x>=r.left-1.5&&x<=r.right+1.5&&y>=r.top-1.5&&y<=r.bottom+1.5;" +
        "var item={id:id,decId:decId,len:len,note:note,l:r.left,tp:r.top,rt:r.right,bt:r.bottom};" +
        "if(!byDec[decId])byDec[decId]=[];byDec[decId].push(item);" +
        "if(hitExact&&!${if (tinyOnly) "true" else "false"})exact.push(item);" +
        "else if(isTiny&&x>=r.left-7&&x<=r.right+7&&y>=r.top-7&&y<=r.bottom+7)tiny.push(item);}" +
        "if(exact.length===0&&!${if (tinyOnly) "true" else "false"}){" +
        "for(var dk in byDec){var grp=byDec[dk];if(grp.length<2)continue;" +
        "grp.sort(function(a,b){return a.tp-b.tp;});" +
        "for(var g=0;g<grp.length-1;g++){var a=grp[g],b=grp[g+1];" +
        "if(y>=a.bt-2&&y<=b.tp+2&&(b.tp-a.bt)<=18){" +
        "var minX=Math.min(a.l,b.l)-4,maxX=Math.max(a.rt,b.rt)+4;" +
        "if(x>=minX&&x<=maxX){lineGap.push(a);break;}}}}}" +
        "var list=exact.length>0?exact:(lineGap.length>0?lineGap:tiny);" +
        "if(list.length===0)return '';" +
        "list.sort(function(a,b){if(a.len!==b.len)return a.len-b.len;" +
        "if(a.note!==b.note)return b.note-a.note;return b.id-a.id;});" +
        "var w=list[0];" +
        "var sameDec=byDec[w.decId]||[w];" +
        "sameDec.sort(function(a,b){if(Math.abs(a.tp-b.tp)>4)return a.tp-b.tp;return a.l-b.l;});" +
        "var firstL=sameDec[0],lastL=sameDec[sameDec.length-1];" +
        "var minT=w.tp,maxB=w.bt,minL=w.l,maxR=w.rt;" +
        "for(var j=0;j<sameDec.length;j++){var br=sameDec[j];" +
        "if(br.tp<minT)minT=br.tp;if(br.bt>maxB)maxB=br.bt;" +
        "if(br.l<minL)minL=br.l;if(br.rt>maxR)maxR=br.rt;}" +
        "return JSON.stringify({id:w.id,l:minL,tp:minT,rt:maxR,bt:maxB,sl:firstL.l,sb:firstL.bt,er:lastL.rt,eb:lastL.bt,vw:vw,vh:vh});})()"
    )
    val decoded = runCatching {
        if (raw.isNullOrBlank() || raw == "null") ""
        else JSONTokener(raw).nextValue() as? String ?: ""
    }.getOrDefault("")
    if (!decoded.startsWith("{")) return null
    val obj = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
    val id = obj.optLong("id", 0L).takeIf { it > 0L } ?: return null
    val vw = obj.optDouble("vw", 0.0)
    val vh = obj.optDouble("vh", 0.0)
    val bounds = cssRectToHostTopAndBottom(
        left = obj.optDouble("l"),
        top = obj.optDouble("tp"),
        right = obj.optDouble("rt"),
        bottom = obj.optDouble("bt"),
        viewportWidth = vw,
        viewportHeight = vh,
        hostWidthPx = hostWidthPx,
        hostHeightPx = hostHeightPx
    )
    val startTip = if (vw > 0.0 && vh > 0.0 && obj.has("sl") && obj.has("sb")) {
        Offset(
            (obj.optDouble("sl").coerceIn(0.0, vw) / vw * hostWidthPx).toFloat(),
            (obj.optDouble("sb").coerceIn(0.0, vh) / vh * hostHeightPx).toFloat()
        )
    } else null
    val endTip = if (vw > 0.0 && vh > 0.0 && obj.has("er") && obj.has("eb")) {
        Offset(
            (obj.optDouble("er").coerceIn(0.0, vw) / vw * hostWidthPx).toFloat(),
            (obj.optDouble("eb").coerceIn(0.0, vh) / vh * hostHeightPx).toFloat()
        )
    } else null
    return HighlightJsHit(
        id = id,
        topAnchor = bounds?.first,
        bottomY = bounds?.second,
        startTip = startTip,
        endTip = endTip
    )
}

internal suspend fun resolveHighlightAnchorInJs(
    controller: ReadiumReaderController,
    hlId: Long,
    hostWidthPx: Float,
    hostHeightPx: Float
): Pair<Offset, Float>? {
    if (hostWidthPx <= 0f || hostHeightPx <= 0f) return null
    val raw = controller.evaluateJs(
        "(function(){var vw=window.innerWidth||0,vh=window.innerHeight||0;" +
        "var els=document.querySelectorAll('.ot-hl-box[data-ot-hl-id=\"$hlId\"]');" +
        "if(!els||els.length===0||vw<=0||vh<=0)return '';" +
        "var minT=1e9,maxB=-1e9,minL=1e9,maxR=-1e9;" +
        "for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();" +
        "if(r.width<=0||r.height<=0)continue;" +
        "if(r.top<minT)minT=r.top;if(r.bottom>maxB)maxB=r.bottom;" +
        "if(r.left<minL)minL=r.left;if(r.right>maxR)maxR=r.right;}" +
        "if(minT>maxB)return '';" +
        "return JSON.stringify({l:minL,tp:minT,rt:maxR,bt:maxB,vw:vw,vh:vh});})()"
    )
    val decoded = runCatching {
        if (raw.isNullOrBlank() || raw == "null") ""
        else JSONTokener(raw).nextValue() as? String ?: ""
    }.getOrDefault("")
    if (!decoded.startsWith("{")) return null
    val obj = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
    return cssRectToHostTopAndBottom(
        left = obj.optDouble("l"),
        top = obj.optDouble("tp"),
        right = obj.optDouble("rt"),
        bottom = obj.optDouble("bt"),
        viewportWidth = obj.optDouble("vw"),
        viewportHeight = obj.optDouble("vh"),
        hostWidthPx = hostWidthPx,
        hostHeightPx = hostHeightPx
    )
}

internal class OmniTrackSelectionBridge(
    private val onChanging: () -> Unit,
    private val onChanged: (String) -> Unit,
    private val onScrollProg: (Double, Boolean, Boolean) -> Unit,
    private val onDragEdge: (dir: Int, prox: Float, xFrac: Float, yFrac: Float, movedEnd: String, diag: String) -> Unit = { _, _, _, _, _, _ -> },
    private val onScrollMetrics: (scrollTop: Double, scrollHeight: Double, innerHeight: Double) -> Unit = { _, _, _ -> }
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onSelectionChanging() {
        mainHandler.post { onChanging() }
    }

    @JavascriptInterface
    fun onSelectionChanged(payloadJson: String) {
        mainHandler.post { onChanged(payloadJson) }
    }

    @JavascriptInterface
    fun onSelectionDragEdge(dir: Int, prox: Float, xFrac: Float, yFrac: Float, movedEnd: String) {
        onSelectionDragEdgeDiag(dir, prox, xFrac, yFrac, movedEnd, "")
    }

    @JavascriptInterface
    fun onSelectionDragEdgeDiag(
        dir: Int,
        prox: Float,
        xFrac: Float,
        yFrac: Float,
        movedEnd: String,
        diag: String
    ) {
        val safeEnd = if (movedEnd == "start") "start" else "end"
        mainHandler.post {
            onDragEdge(
                dir.coerceIn(-1, 1),
                if (prox.isFinite()) prox.coerceIn(0f, 1f) else 0f,
                if (xFrac.isFinite()) xFrac.coerceIn(0f, 1f) else 0.5f,
                if (yFrac.isFinite()) yFrac.coerceIn(0f, 1f) else 0.5f,
                safeEnd,
                diag
            )
        }
    }

    @JavascriptInterface
    fun onScrollProgress(scrollTop: Double, scrollHeight: Double, innerHeight: Double) {
        val maxScroll = (scrollHeight - innerHeight).coerceAtLeast(1.0)
        val prog = (scrollTop / maxScroll).coerceIn(0.0, 1.0)
        val atTop = scrollTop <= 2.0
        val atBottom = (scrollTop + innerHeight) >= (scrollHeight - 6.0)
        mainHandler.post {
            onScrollProg(prog, atTop, atBottom)
            if (scrollHeight.isFinite() && innerHeight.isFinite() && scrollHeight > 1.0 && innerHeight > 1.0) {
                onScrollMetrics(scrollTop.coerceAtLeast(0.0), scrollHeight, innerHeight)
            }
        }
    }
}
