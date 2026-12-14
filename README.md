# Java 知识助手

本地运行的 Java 和通用问答助手。前端使用 Vue 3 和 Vite，后端使用 Spring Boot、MyBatis 和 MySQL。回答支持本地 Ollama 和云端 OpenAI、DeepSeek 流式生成，登录后可以查看个人历史并继续追问。

## 目录

| 目录 | 内容 |
| --- | --- |
| [backend](backend) | Spring Boot 2.7.18 后端，兼容 JDK 8 |
| [backend/src/main/java/dev/javaagent/controller](backend/src/main/java/dev/javaagent/controller) | 登录、问答、历史与配置接口 |
| [backend/src/main/java/dev/javaagent/service](backend/src/main/java/dev/javaagent/service) | 登录会话、对话事务、知识检索和模型调用 |
| [backend/src/main/resources/mapper](backend/src/main/resources/mapper) | MyBatis Mapper XML |
| [frontend](frontend) | Vue 3 页面、会话组件和 API 客户端 |

## 连接已有 MySQL

在已有的 MySQL 5.7.8+ 或 8.0 实例中准备数据库。之前已经运行过本项目时，继续使用原来的数据库，账号和历史会保留。

```sql
CREATE DATABASE IF NOT EXISTS java_knowledge_agent CHARACTER SET utf8mb4;
```

建表脚本在 [schema.sql](backend/src/main/resources/db/schema.sql)。默认自动创建项目表，数据库账号需要相应建表和读写权限。如果管理员已建好表，可以设置 `MYSQL_INITIALIZE=false`。

## 启动后端

需要 JDK 8 或更高版本、Maven 3.9 和可访问的模型服务。以下 PowerShell 命令从仓库根目录运行，按实际数据库填写连接信息。使用云端服务时，先设置下节中的环境变量。

```powershell
$env:APP_PROFILE = 'dev'
$env:BACKEND_PORT = '8090'
$env:MYSQL_URL = 'jdbc:mysql://127.0.0.1:3306/java_knowledge_agent?sslMode=DISABLED&characterEncoding=UTF-8&connectTimeout=3000&socketTimeout=15000'
$env:MYSQL_USER = '已有的 MySQL 用户名'
$credential = Read-Host '请输入 MySQL 密码' -AsSecureString
$env:MYSQL_PASSWORD = [System.Net.NetworkCredential]::new('', $credential).Password
mvn -f backend/pom.xml clean package
java -jar .\backend\target\java-knowledge-agent.jar
```

基础配置在 [application.yml](backend/src/main/resources/application.yml)，开发覆盖项在 [application-dev.yml](backend/src/main/resources/application-dev.yml)。`APP_PROFILE=dev` 或 `SPRING_PROFILES_ACTIVE=dev` 都可启用开发配置。使用外部配置时，把覆盖文件放在 Java 启动目录下的 `config/`。远程 MySQL 连接请配置对应的 TLS 参数。

| 环境变量 | 配置项 | 默认值 |
| --- | --- | --- |
| `BACKEND_PORT` | `server.port` | `8090`，也兼容原 `PORT` |
| `APP_HOST` | `server.address` | `127.0.0.1` |
| `APP_FRONTEND_ORIGIN` | `agent.web.frontend-origin` | dev 下为 `http://127.0.0.1:8081` |
| `APP_ORIGIN` | `agent.web.public-origin` | 本机开发留空 |
| `MYSQL_URL`、`MYSQL_USER`、`MYSQL_PASSWORD` | `spring.datasource` | 本机 MySQL 和指定账号 |
| `MYSQL_INITIALIZE` | `agent.database.initialize` | `true` |
| `APP_SESSION_HOURS` | `agent.auth.session-hours` | `24` |
| `APP_REGISTRATION_ENABLED` | `agent.auth.registration-enabled` | `true` |
| `OLLAMA_URL`、`OLLAMA_MODEL` | `agent.ollama` | 本机 `11434`、`qwen2.5:3b` |
| `OLLAMA_TIMEOUT_SECONDS` | `agent.ollama.timeout-seconds` | 默认 `180` 秒，dev 下为 `300` 秒 |
| `OLLAMA_CPU_ONLY` | `agent.ollama.cpu-only` | `false`，使用 CPU 的环境可继续设置 `true` |
| `MODEL_PROVIDER` | `agent.model.provider` | `ollama`，也支持 `openai`、`deepseek`、`compatible` |
| `CLOUD_MODEL_TIMEOUT_SECONDS` | `agent.cloud.timeout-seconds` | 默认 `180` 秒，dev 下为 `300` 秒 |

## 使用云端模型

在启动后端的同一个 PowerShell 中选择一种配置。使用 IDEA 时，把对应变量填入后端运行配置的 Environment variables。切换服务商或模型后需重启后端。

**OpenAI**

```powershell
$env:MODEL_PROVIDER = 'openai'
$env:OPENAI_MODEL = 'gpt-4.1-mini'
$key = Read-Host '输入 OpenAI API Key' -AsSecureString
$env:OPENAI_API_KEY = [System.Net.NetworkCredential]::new('', $key).Password
```

**DeepSeek**

```powershell
$env:MODEL_PROVIDER = 'deepseek'
$env:DEEPSEEK_MODEL = 'deepseek-flash'
$key = Read-Host '输入 DeepSeek API Key' -AsSecureString
$env:DEEPSEEK_API_KEY = [System.Net.NetworkCredential]::new('', $key).Password
```

| 服务商 | 可覆盖的 API 基础地址 | 其他环境变量 |
| --- | --- | --- |
| OpenAI | `OPENAI_BASE_URL=https://api.openai.com/v1` | `OPENAI_MODEL`、`OPENAI_API_KEY` |
| DeepSeek | `DEEPSEEK_BASE_URL=https://api.deepseek.com` | `DEEPSEEK_MODEL`、`DEEPSEEK_API_KEY` |
| 其他兼容接口 | `COMPATIBLE_BASE_URL` 填写厂商提供的 HTTPS 基础地址 | 设置 `MODEL_PROVIDER=compatible` 并填写 `COMPATIBLE_MODEL`、`COMPATIBLE_API_KEY` |

后端会在基础地址后拼接 `/chat/completions`。兼容接口需要接受 Bearer API Key 并返回 Chat Completions SSE。DeepSeek 默认使用非思考模式生成回答。API Key 只在后端配置，请从环境变量或部署平台的密钥管理注入。

页面顶部会显示当前服务商和模型。「云端模型已配置」表示后端已读取基础地址、模型名和密钥，发送一条消息即可验证实际连接。云端生成会把本次问题、用于追问的历史上下文及匹配的知识条目发送给所选服务商，调用由该服务商计费。使用 `MODEL_PROVIDER=ollama` 可切回本地模型。

## 启动前端

另开一个 PowerShell。使用 Node.js 20.19+ 或 22.12+，在仓库根目录执行：

```powershell
cd frontend
npm ci
npm run dev
```

打开 [http://127.0.0.1:8081](http://127.0.0.1:8081)。Vite 将 `/api` 转发给 [http://127.0.0.1:8090](http://127.0.0.1:8090)。修改后端端口时，同步设置前端的 `API_TARGET`。修改前端端口时，分别设置 `FRONTEND_PORT` 和后端的 `APP_FRONTEND_ORIGIN`。

`npm run build` 输出 `frontend/dist`。独立部署静态文件时，在同一访问域名下将 `/api` 代理给后端，保留原始 Host，并关闭流式接口的响应缓冲。对外提供 HTTPS 时，按实际访问地址配置 `APP_ORIGIN`。

## 登录与历史

现有账号可以继续登录。所有受保护的接口由 [ApiInterceptor](backend/src/main/java/dev/javaagent/config/ApiInterceptor.java) 读取并校验登录会话，查询对话时使用当前账号的用户 ID。若依 SSO 的跳转、回调和身份绑定将在确认现有系统协议后接入。

如需迁移旧浏览器记录，使用原浏览器和原访问地址登录，在侧栏选择「导入浏览器中的旧对话」。同一账号重复导入不会创建副本。

## 回答操作

- 点赞、评价和文字反馈按回答版本保存。点击已选中的点赞可取消。
- 重新生成沿用原问题，用流式响应返回新版本。版本切换可查看之前的回答。后续提问使用每条历史消息最近的可用回答作为上下文。
- 复制将所选回答的原始文本放入剪贴板。分享可生成和撤销链接，持有链接的人只可查看该条问题和对应的回答。跨设备分享需要对方能访问该应用的地址。

升级时，默认由后端创建 `agent_answer_revision`、`agent_answer_feedback` 和 `agent_answer_share`。如果设置了 `MYSQL_INITIALIZE=false`，先在已有数据库上执行 [schema.sql](backend/src/main/resources/db/schema.sql)。

`POST /api/chat` 使用 NDJSON，事件包括 `start`、`delta`、`done` 和 `error`。服务端从当前用户的会话中读取最近四轮成功问答作为上下文。

`POST /api/conversations/{id}/turns/{turnId}/retry` 使用同样的 NDJSON 事件，请求体包含 UUID 格式的 `requestId`。响应的 `turn.version` 标识回答版本，原始回答为版本 1。

## 查看后端日志

后端同时输出到控制台和启动目录下的 `logs/hui-ai.log`。用 `APP_LOG_DIR` 指定日志目录。按天或单文件达到 20 MB 时滚动归档，归档最多保留 30 天，总量上限 1 GB。

- `agent.auth` 记录注册、登录和退出的账号、客户端地址、结果及耗时。登录失败时记录格式有效的尝试账号。
- `agent.api` 记录请求方法、路由模板、登录账号、客户端地址、HTTP 状态、处理结果和总耗时。使用代理时，地址可能是代理服务器的地址。
- `agent.model` 记录模型服务商、模型名、生成结果与耗时。流式请求在结束时记录接口耗时。HTTP 200 时也要查看 `result`，例如 `MODEL_ERROR` 表示生成失败，`KNOWLEDGE_FALLBACK` 表示使用了内置资料。

在浏览器网络面板中找到响应头 `X-Trace-Id`，按该值搜索日志即可关联同一次请求。日志使用路由模板，省略查询参数、请求正文、回答正文、认证头和分享令牌。

```powershell
Get-Content .\logs\hui-ai.log -Tail 50 -Wait
```

## 停止回答

首次回答和重新生成期间，点击输入框右下角的「停止回答」。已生成的片段会保存到对应版本，标记为「已停止回答」，后续追问跳过该片段。可以继续提问或点击「重新生成」。

流式响应的 `start` 事件包含本次生成的 `streamId`。登录用户通过 `POST /api/chat/{streamId}/stop` 停止自己的生成任务。原响应以 `done` 事件返回 `reply.mode=stopped`。后端尝试断开上游模型连接，云端服务实际停止时间及计费用量由服务商决定。运行中的任务保存在单个后端进程内，多实例部署请把停止请求路由到原实例。

## 手机端和 Android App

手机浏览器和 Android 客户端共用 Vue 界面和 Spring Boot 会话。App 在线加载网站，模型密钥、MySQL 和知识库都由后端管理。手机端回车换行，点击「发送」提交，生成中可点击「停止回答」。点击「历史」查看账号和会话，点击遮罩或关闭按钮返回。

### 无域名时通过 USB 调试

1. 在电脑上以 `dev` 配置启动后端，端口使用 8090。进入 `frontend` 目录，执行 `npm.cmd ci` 和 `npm.cmd run dev`，确认电脑可打开 `http://127.0.0.1:8081`。
2. 手机启用 USB 调试，数据线连接电脑并授权。在已安装 Android SDK Platform-Tools 的终端执行下列命令。

```powershell
adb devices
adb reverse tcp:8081 tcp:8081
```

3. 手机浏览器打开 `http://127.0.0.1:8081`，或安装调试 APK 后点击「USB 调试连接本机 8081」。更换连接后可重新执行端口转发。该模式需要电脑上的前后端持续运行。

### 构建与发布

用 Android Studio 打开仓库中的 `android` 目录。构建使用 JDK 17、Gradle 8.13 和 Android SDK 36。使用本地 Gradle 发行版时在 Android Studio 的 Gradle 设置中选择对应安装目录。也可在已安装 Gradle 的终端执行下列命令。

```powershell
Set-Location android
gradle :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

发布前，部署 `frontend/dist` 到 HTTPS 站点根目录，按上文配置同源 `/api` 和 `APP_ORIGIN`。首次打开 App 时填网站地址，例如 `https://ai.example.com`。返回键可切换网站。要锁定地址，在本机 Gradle 用户目录的 `gradle.properties` 设置 `huiSite=https://ai.example.com` 后重新打包。正式版只允许 HTTPS。

Android Studio 中选择 **Build → Generate Signed Bundle / APK**，选择 Android App Bundle 或 APK 并使用自己的签名密钥构建 release。项目默认包名为 `dev.huiai.mobile`，首次发布前确定包名，后续更新保留签名并递增 `versionCode`。iPhone 可通过 Safari 打开已部署的网站，选择「分享 → 添加到主屏幕」。

## 私有知识库与 RAG

登录后从侧栏打开「私有知识库」，新建知识库和分类，上传文档或录入标准问答。保存后即可做关键词检索。点击资料旁的「向量化」建立语义索引，然后在「检索测试」中输入问题，核对片段和来源。点击「用于对话」或在聊天输入区选择知识库后再提问。默认不选库。

### 升级和配置

沿用现有 MySQL。默认 MYSQL_INITIALIZE=true，后端启动时使用 [schema.sql](backend/src/main/resources/db/schema.sql) 建表。关闭初始化或应用账户无建表权限时，由数据库管理员在原库中依次执行该文件末尾四条 CREATE TABLE 语句。升级前备份原库。

| 表名 | 用途 |
| --- | --- |
| agent_knowledge_base | 记录所属用户、库名称和启用状态 |
| agent_knowledge_category | 库内分类，删除分类后资料转为未分类 |
| agent_knowledge_document | 文档或标准问答的标题、分类、启用状态和索引模型 |
| agent_knowledge_chunk | 按序保存提取的正文片段或标准问答内容 |

语义检索需要 Ollama 和 Qdrant。在后端所在电脑启动 Ollama 和 Docker，再执行以下命令。已有 Qdrant 服务可直接配置地址。

```powershell
ollama pull bge-m3
docker run -d --name hui-qdrant -p 127.0.0.1:6333:6333 -v hui_qdrant_data:/qdrant/storage qdrant/qdrant:v1.15.5
```

后端配置见 [application.yml](backend/src/main/resources/application.yml) 的 agent.rag。默认 QDRANT_URL 为 http://127.0.0.1:6333，按需设置 QDRANT_API_KEY。RAG_MIN_SCORE 默认为 0.55。嵌入服务沿用 OLLAMA_URL 和 OLLAMA_CPU_ONLY。修改 RAG_EMBEDDING_MODEL 后重启后端，逐条重新向量化。只切换回答模型无需重建索引。容器部署时请使用后端可访问的内部服务地址。

### 使用限制和隐私

- 支持有文字层的 PDF、DOC/DOCX、XLS/XLSX、UTF-8 TXT、MD 和 Markdown。单文件上限 10 MB，正文最多 20 万字符，PDF 最多 500 页。扫描件需先做 OCR。系统保存提取的文本，原文件请自行保留。
- 每个账号仅能检索自己的启用资料。标准问题完全匹配优先，检索测试最多展示 5 条，回答最多引用 3 条。向量服务不可用时仍可按关键词检索。删除已向量化资料或其所属库时需保持 Qdrant 在线，以便清理向量。
- 文本片段存入 MySQL，向量和关联标识存入 Qdrant。请限制两者的网络访问并一并备份。向量化会将文本发给配置的 Ollama。选择云端回答模型时，命中的片段会发送给该服务商。资料必须留在本机时，请使用本机的嵌入和回答模型。分享回答前请检查正文是否包含敏感信息。
