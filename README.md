# Java 知识助手

本地运行的 Java 和通用问答助手。使用 JDK 8、MySQL、原生网页和 Ollama。登录后可以创建对话、打开个人历史并继续追问，回答在网页上逐段显示。Java 模式会检索内置知识条目，匹配时附上参考链接，模型故障时也可查看匹配条目。

## 连接已有 MySQL

使用现有 MySQL 5.7.8+ 或 8.0 实例。在现有数据库客户端连接该实例，若目标库尚未创建，可以执行：

```sql
CREATE DATABASE IF NOT EXISTS java_knowledge_agent CHARACTER SET utf8mb4;
```

建表脚本位于 [db/schema.sql](src/main/resources/db/schema.sql)。默认会在已存在的库中建立项目表，数据库账号需要读写权限以及建表权限。如果表由管理员提前创建，可设置 `MYSQL_INITIALIZE=false`，让应用只使用读写权限。

## 配置和启动

项目配置在 [application.yml](src/main/resources/application.yml) 和 [application-dev.yml](src/main/resources/application-dev.yml)。设置 `APP_PROFILE=dev` 后，开发配置覆盖基础配置。配置文件也可放在 JAR 启动目录下的 `config/` 中，应用按基础配置、开发配置的顺序读取，每层的外部文件覆盖同层内置配置。环境变量优先级最高。外部配置目录可通过 `APP_CONFIG_DIR` 调整。

| 配置 | 对应环境变量 | 默认值 |
| --- | --- | --- |
| `server.host` | `APP_HOST` | `127.0.0.1` |
| `server.port` | `PORT` | `8080`，开发环境为 `8081` |
| `server.origin` | `APP_ORIGIN` | 本地访问时留空 |
| `database.url` | `MYSQL_URL` | 本机 `3306` 端口下的 `java_knowledge_agent` 库 |
| `database.username` | `MYSQL_USER` | `java_agent` |
| `database.password` | `MYSQL_PASSWORD` | 运行前填写已有账号的密码 |
| `database.initialize` | `MYSQL_INITIALIZE` | `true` |
| `auth.session-hours` | `APP_SESSION_HOURS` | `24` |
| `auth.registration-enabled` | `APP_REGISTRATION_ENABLED` | `true` |
| `ollama.url` | `OLLAMA_URL` | `http://127.0.0.1:11434` |
| `ollama.model` | `OLLAMA_MODEL` | `qwen2.5:3b` |
| `ollama.timeout-seconds` | `OLLAMA_TIMEOUT_SECONDS` | `180`，开发环境为 `300` |
| `ollama.cpu-only` | `OLLAMA_CPU_ONLY` | `false` |

使用 JDK 8 或更高版本和 Maven 3.9。在 PowerShell 中，按现有 MySQL 实例修改示例连接信息：

```powershell
$env:APP_PROFILE = 'dev'
$env:MYSQL_URL = 'jdbc:mysql://127.0.0.1:3306/java_knowledge_agent?sslMode=DISABLED&characterEncoding=UTF-8&connectTimeout=3000&socketTimeout=15000'
$env:MYSQL_USER = '你的已有 MySQL 用户名'
$credential = Read-Host '请输入 MySQL 密码' -AsSecureString
$env:MYSQL_PASSWORD = [System.Net.NetworkCredential]::new('', $credential).Password
mvn clean package
java -jar .\target\java-knowledge-agent.jar
```

打开 [http://127.0.0.1:8081](http://127.0.0.1:8081)，点击「创建账号」。用户名为 3 至 32 个英文字符、数字或下划线，密码长度为 12 至 128 个字符。账号创建后会自动登录。

应用默认只监听本机。使用反向代理提供 HTTPS 时，需要设置对应的 `server.origin` 并保留原始 Host。默认 MySQL URL 面向本机开发。连接远程数据库时，请配置相应的 TLS 连接参数。

### Ollama

启动已有 Ollama 服务，使用 `ollama list` 查看模型。需要下载默认模型时执行 `ollama pull qwen2.5:3b`。之前使用 CPU 推理的话，可以继续设置 `$env:OLLAMA_CPU_ONLY = 'true'`。助手遇到已识别的 CUDA 内核错误时，会在尚未生成文本的情况下尝试用 CPU 重试。

## 账号和历史

账号、登录会话、对话和消息存放在 MySQL 的 `agent_user`、`agent_session`、`agent_conversation` 和 `agent_turn` 表。历史按当前登录账号查询，同一账号在其他浏览器登录后可打开自己的会话。

如需迁移旧版记录，请使用原来的浏览器和访问地址登录，在侧栏确认「导入浏览器中的旧对话」。旧记录会导入当前账号。同一账号重复导入同一批记录时，会合并到已有会话。

## 问答接口

`POST /api/chat` 需要登录。请求接收 `question`、`assistantType`（`java` 或 `general`）、可选 `conversationId` 和可选 `requestId`（消息 UUID）。服务端从该账号的会话中读取最近四轮成功问答作为上下文。

响应使用 NDJSON，每行一个 JSON 事件。

| 事件 | 内容 |
| --- | --- |
| `start` | 已保存的会话与问题 |
| `delta` | 模型生成的一段文本 |
| `done` | 已保存的完整消息，含答案、参考资料及模型错误详情 |
| `error` | 流启动后发生的保存错误 |

模型未能完成推理时，已收到的片段和错误信息会保存在该条消息中。Java 内置知识条目可在模型出错时作为回退答案。
