# Java 知识助手

一个本地运行的 Java 问答助手。可以问 Java 基础、集合、并发、JVM、Spring 和 Maven，也可以贴代码询问原理或排查思路。默认按 Java 8 回答，涉及更高版本时会说明适用版本。

项目使用 JDK 自带的 HTTP 服务、Gson、原生网页和 Ollama。聊天时先用关键词查找内置知识条目，再把相关资料与最近几条消息一起交给模型。页面会展示匹配条目的参考链接。如果 Ollama 无法调用，匹配到的问题仍会返回内置条目。

## 本地运行

需要 JDK 8 或更高版本，以及 Maven 3.9。安装 [Ollama](https://ollama.com/download) 并启动服务，然后在终端执行：

```sh
ollama pull qwen2.5:3b
mvn clean package
java -jar target/java-knowledge-agent.jar
```

打开 [http://127.0.0.1:8080](http://127.0.0.1:8080)。可以先问「Spring 事务自调用为什么可能失效？」或「volatile 为什么不能保证 count++ 的原子性？」，再追问「能举个例子吗？」。应用默认只监听本机，会话历史保存在当前页面内，刷新后会清空。

### 切换模型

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
| `PORT` | `8080` | 助手页面端口 |

## 接口与知识条目

`POST /api/chat` 接收 JSON，例如 `{"question":"Java 线程池如何关闭？","history":[]}`。响应包括 `answer`、`mode` 和 `sources`。返回模式为 `model`（模型回答）、`knowledge`（内置条目）或 `unavailable`（模型不可用且无匹配条目）。`history` 可传当前会话最近的消息，每条含 `role` 和 `content`。

维护知识条目时，编辑 [knowledge.json](src/main/resources/knowledge.json)，填写标题、关键词、答案和官方参考链接，再重新打包运行。
