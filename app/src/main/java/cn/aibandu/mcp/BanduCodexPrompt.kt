package cn.aibandu.mcp

internal object BanduCodexPrompt {
    fun create(url: String,certificate: String,password: String): String = """
        |请直接在我的 Windows 电脑上配置 Codex 的「伴读」MCP，并检查连接。电脑已连到手机热点或与手机同一个局域网。手机上的伴读服务应保持开启。
        |
        |1. 读取本机 Codex 配置。若定义了 CODEX_HOME，使用其中的 config.toml，否则使用 %USERPROFILE%\.codex\config.toml。在现有文件里创建或更新下面两项，保留同一服务器的其他设置和其他 MCP。已有同名表时更新它，不要另建重复表。
        |
        |```toml
        |[mcp_servers.bandu]
        |url = "$url"
        |bearer_token_env_var = "BANDU_MCP_TOKEN"
        |```
        |
        |2. 将下面的手机配对证书保存为 Codex 配置目录下的 bandu\bandu-mcp-ca.pem。将 CODEX_CA_CERTIFICATE 的 Windows 用户环境变量设为该文件的绝对路径。如果已有 CODEX_CA_CERTIFICATE 或 SSL_CERT_FILE 指向其他有效 CA 文件，请在 bandu 目录生成合并后的 PEM，把原有证书和本证书各保留一份，并让 CODEX_CA_CERTIFICATE 指向合并文件。
        |
        |```pem
        |${certificate.trim()}
        |```
        |
        |3. 将 Windows 用户环境变量 BANDU_MCP_TOKEN 设置为下面一行的密码。不要把密码写进 config.toml，也不要在验证输出或回复中重复密码。验证时给新启动的 Codex 或测试进程传入这两个环境变量。
        |
        |$password
        |
        |4. 验证这个服务能通过 HTTPS 完成 MCP 初始化并发现工具。先做只读检查。若当前 Codex 桌面进程仍使用旧环境，告诉我完全退出并重开，再检查 bandu。若连不上，报告失败发生在 TCP、证书、密码还是 MCP 协议这一步，并提示核对手机是否仍显示同一个服务地址。
    """.trimMargin()
}
