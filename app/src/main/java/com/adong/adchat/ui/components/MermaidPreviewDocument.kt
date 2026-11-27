package com.adong.adchat.ui.components

internal object MermaidPreviewDocument {
    const val ASSET_SCRIPT_URL = "https://mermaid.local/mermaid.min.js"

    /** Do not let a quoted closing script tag terminate the bundled library element. */
    fun sanitizeScript(script: String): String = script.replace(Regex("</(?i:script)")) { "<\\/script" }

    /** Source is data inside a JS literal, including line separators and closing script tags. */
    private fun stringLiteral(source: String): String = buildString(source.length + 2) {
        append('\'')
        for (ch in source) when (ch) {
            '\\' -> append("\\\\")
            '\'' -> append("\\'")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '<' -> append("\\u003C")
            '\u2028' -> append("\\u2028")
            '\u2029' -> append("\\u2029")
            else -> append(ch)
        }
        append('\'')
    }

    /** [script] must already have passed through [sanitizeScript] (once per process). */
    fun wrap(source: String, script: String, dark: Boolean = false): String =
        buildHtml(source, inlineScript = script, dark = dark)

    /** Lightweight HTML shell loading the bundled 3.4MB script via `shouldInterceptRequest`. */
    fun wrapWithLocalAsset(source: String, dark: Boolean = false): String =
        buildHtml(source, inlineScript = null, dark = dark)

    private fun buildHtml(source: String, inlineScript: String?, dark: Boolean): String {
        val bg = if (dark) "#232320" else "#FFFDFA"
        val fg = if (dark) "#F0EFEA" else "#141413"
        val theme = if (dark) "dark" else "default"
        val scriptSrc = if (inlineScript == null) "https://mermaid.local 'unsafe-inline' 'unsafe-eval'" else "'unsafe-inline' 'unsafe-eval'"
        return buildString((inlineScript?.length ?: 0) + source.length + 1024) {
            append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src ").append(scriptSrc)
            append("; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'\">")
            append("<style>html,body{margin:0;padding:8px;background:").append(bg).append(";color:").append(fg)
            append(";display:flex;justify-content:center;align-items:flex-start;box-sizing:border-box;min-height:100%}")
            append("#g{max-width:100%;overflow-x:auto}#g svg{max-width:100%;height:auto}</style></head><body><div id=\"g\" role=\"img\" aria-label=\"图表\"></div>")
            if (inlineScript != null) {
                append("<script>").append(inlineScript).append("</script>")
            } else {
                append("<script src=\"").append(ASSET_SCRIPT_URL).append("\"></script>")
            }
            append("<script>function renderFailed(){var g=document.getElementById('g');g.setAttribute('role','alert');g.textContent='图表渲染失败，请检查图表代码';}try{")
            append("mermaid.initialize({startOnLoad:false,securityLevel:'strict',theme:'").append(theme).append("'});")
            append("mermaid.render('m1', ").append(stringLiteral(source)).append(")")
            append(".then(r=>{document.getElementById('g').innerHTML=r.svg;}).catch(renderFailed);")
            append("}catch(e){renderFailed();}</script></body></html>")
        }
    }
}
