# Java 知识助手

一个本地运行的问答助手，支持 Java 和通用两种模式。Java 助手覆盖 Java 基础、集合、并发、JVM、Spring 和 Maven，默认给出兼容 Java 8 的示例。通用助手可以写作、润色、制定学习计划或回答日常知识问题。

两种模式共用 Ollama 模型。Java 模式先用关键词查找内置知识条目，并显示匹配条目的参考链接。Java 问题未命中条目时交给模型直接回答。Ollama 无法调用时，匹配到的 Java 问题仍可查看内置条目。通用模式直接调用模型，实时天气、新闻等信息需要另接数据源。

## 本地运行

需要 JDK 8 或更高版本，以及 Maven 3.9。安装 [Ollama](https://ollama.com/download) 并启动服务，然后在终端执行：

```sh
ollama pull qwen2.5:3b
mvn clean package
java -jar target/java-knowledge-agent.jar
```

打开 [http://127.0.0.1:8080](http://127.0.0.1:8080)。在「Java 助手」里可以先问「Spring 事务自调用为什么可能失效？」，再追问「能举个例子吗？」。切到「通用助手」后可以问「帮我写一份开发周报」。应用默认只监听本机。

## 历史对话

发送的问题和收到的回答会自动保存在当前浏览器。点击「历史对话」里的条目可以恢复并继续追问，「新对话」会开启一个空白会话。Java 和通用助手各自保留当前打开的对话，模型只会收到当前对话最近四轮成功的问答作为上下文。即使模型暂时不可用，也可以浏览已有记录。

请使用同一个浏览器和访问地址查看历史。例如，`http://127.0.0.1:8081` 和 `http://localhost:8081` 的浏览器存储独立。清除站点数据会移除本机记录。

## 模型配置

先用 `ollama pull` 下载其他对话模型，再通过环境变量指定模型。以下是在 Windows PowerShell 中切换到 `qwen2.5:7b` 的例子：

```powershell
ollama pull qwen2.5:7b
$env:OLLAMA_MODEL = "qwen2.5:7b"
java -jar target/java-knowledge-agent.jar
```

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `OLLAMA_MODEL` | `qwen2.5:3b` | Ollama 对话模型名 |
| `OLLAMA_URL` | `http://127.0.0.1:11434` | Ollama 服务地址 |
| `OLLAMA_TIMEOUT_SECONDS` | `180` | 等待模型生成回复的读取超时，单位为秒 |
| `OLLAMA_CPU_ONLY` | `false` | 设为 `true` 时，助手请求 Ollama 只使用 CPU 推理 |
| `PORT` | `8080` | 助手页面端口 |

页面显示「已检测到本地模型」时，表示配置的模型出现在 Ollama 的模型列表里。问答失败时，页面和 Java 启动窗口会显示生成请求的错误详情。如果 Ollama 返回 `CUDA error: device kernel image is invalid`，助手会尝试用 CPU 重新生成，成功后本次运行期间继续用 CPU。Windows PowerShell 中可在启动 Java 前设置 `$env:OLLAMA_CPU_ONLY = 'true'` 直接使用 CPU，或通过 `$env:OLLAMA_TIMEOUT_SECONDS = '300'` 给首次加载模型留出更多时间。

## 接口与知识条目

`POST /api/chat` 接收 JSON，例如 `{"question":"帮我写一份开发周报","assistantType":"general","history":[]}`。`assistantType` 可选 `java` 或 `general`，省略时使用 `java`。`history` 可传当前模式最近的消息，每条含 `role` 和 `content`。

响应包括 `answer`、`mode` 和 `sources`。返回模式为 `model`（模型回答）、`knowledge`（Java 内置条目）或 `unavailable`（当前问题无法作答）。通用模式和未匹配到 Java 条目的问题返回空引用列表。调用 Ollama 失败时，响应还包含 `modelError`。

维护知识条目时，编辑 [knowledge.json](src/main/resources/knowledge.json)，填写标题、关键词、答案和官方参考链接，再重新打包运行。
