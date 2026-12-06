package com.tvbox.app.data

import kotlinx.coroutines.CoroutineScope

internal fun videoApiConfigServer(
    scope: CoroutineScope,
    onSubmit: suspend (String) -> PhoneFormSubmission,
    onExpired: suspend () -> Unit = {},
    hostProvider: () -> String = ::phoneFormLocalAddress,
    ttlMillis: Long = PHONE_FORM_TTL_MILLIS * 2,
): PhoneFormServer = PhoneFormServer(
    parentScope = scope,
    submitPath = "/save",
    renderForm = { token, values, error ->
        configPage(token, values["entries"].orEmpty(), error)
    },
    savedPage = { "已同步到电视" },
    onSubmit = { values -> onSubmit(values["entries"].orEmpty()) },
    onExpired = onExpired,
    hostProvider = hostProvider,
    ttlMillis = ttlMillis,
)

private fun configPage(
    token: String,
    entries: String = "",
    error: String? = null,
): String {
    return """
        <!doctype html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1" />
          <title>HGTV 视频接口 · 批量添加</title>
          <style>
            body { margin: 0; font-family: sans-serif; background: #10141f; color: #f5f7fb; }
            main { max-width: 560px; margin: 0 auto; padding: 24px 16px 40px; }
            h1 { font-size: 24px; margin: 0 0 8px; }
            p { color: #b8c0cf; line-height: 1.6; margin: 8px 0; }
            textarea { width: 100%; box-sizing: border-box; min-height: 260px; border: 1px solid #657084;
              border-radius: 10px; padding: 12px; font-size: 15px; font-family: monospace; background: #171d2a;
              color: #fff; resize: vertical; }
            button { width: 100%; margin-top: 20px; border: 0; border-radius: 10px; padding: 15px;
              font-size: 18px; font-weight: 700; color: #051b17; background: #28d0b0; }
            .panel { background: #1a2130; border: 1px solid #2f3a4f; border-radius: 14px; padding: 16px; }
            .hint { font-size: 14px; color: #8f9bb0; }
            .error { color: #ffb4ab; font-weight: 700; }
          </style>
        </head>
        <body>
          <main>
            <h1>HGTV 视频接口 · 批量添加</h1>
            <div class="panel">
              <p>每行一个接口，格式：<strong>名称,地址</strong> 或只写地址（名称自动取域名）。</p>
              <p class="hint">示例：<br />星辰,https://example.com/api.php/provide/vod<br />https://example.com/api.php/provide/vod</p>
              ${error?.let { "<p class=\"error\">${it.phoneFormEscape()}</p>" }.orEmpty()}
              <form method="post" action="/save">
                <input type="hidden" name="token" value="$token" />
                <textarea name="entries" placeholder="名称,https://example.com/api.php/provide/vod" required>${entries.phoneFormEscape()}</textarea>
                <button type="submit">确认同步到电视</button>
              </form>
            </div>
          </main>
        </body>
        </html>
    """.trimIndent()
}

private fun savedPage(): String {
    return """
        <!doctype html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1" />
          <title>已保存</title>
          <style>
            body { margin: 0; font-family: sans-serif; background: #10141f; color: #f5f7fb; }
            main { max-width: 520px; margin: 0 auto; padding: 34px 18px; }
            h1 { color: #28d0b0; }
            p { color: #b8c0cf; line-height: 1.6; }
          </style>
        </head>
        <body>
          <main>
            <h1>已同步到电视</h1>
            <p>可以回到电视，在设置页选择这个视频接口。</p>
          </main>
        </body>
        </html>
    """.trimIndent()
}
