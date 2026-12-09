"use strict";

const form = document.querySelector("#chat-form");
const input = document.querySelector("#question");
const send = document.querySelector("#send");
const status = document.querySelector("#form-status");
const messages = document.querySelector("#messages");
const welcome = document.querySelector("#welcome");
const connection = document.querySelector("#connection");
const connectionLabel = document.querySelector("#connection-label");
const modelName = document.querySelector("#model-name");
const controls = [...document.querySelectorAll("[data-question], #new-chat, #mobile-reset")];
const history = [];
let pending = false;

function addMessage(role, label, content, sources = []) {
    const article = document.createElement("article");
    article.className = "message " + role;
    const title = document.createElement("div");
    title.className = "message-label";
    title.textContent = label;
    article.append(title);
    const sections = role === "assistant" ? content.split("```") : [content];
    sections.forEach((section, index) => {
        if (index % 2 === 1) {
            const block = document.createElement("pre");
            const code = document.createElement("code");
            code.textContent = section.replace(/^[\w+-]*\r?\n/, "").trimEnd();
            block.append(code);
            article.append(block);
        } else if (section.trim()) {
            const paragraph = document.createElement("p");
            paragraph.textContent = section.trim();
            article.append(paragraph);
        }
    });
    if (sources.length) {
        const links = document.createElement("div");
        links.className = "references";
        links.append("参考资料");
        for (const source of sources) {
            if (!/^https:\/\//.test(source.url)) continue;
            const link = document.createElement("a");
            link.href = source.url;
            link.textContent = source.title;
            link.target = "_blank";
            link.rel = "noopener noreferrer";
            links.append(link);
        }
        article.append(links);
    }
    messages.append(article);
    return article;
}

async function refreshConnection() {
    connection.dataset.state = "checking";
    connectionLabel.textContent = "正在检查模型";
    try {
        const response = await fetch("/api/config");
        if (!response.ok) throw new Error();
        const config = await response.json();
        connection.dataset.state = config.modelReady ? "ready" : "offline";
        connectionLabel.textContent = config.modelReady ? "本地模型就绪" : "本地模型未就绪";
        modelName.textContent = config.model;
    } catch {
        connection.dataset.state = "offline";
        connectionLabel.textContent = "无法检查模型";
    }
}

function setPending(value) {
    pending = value;
    send.disabled = value;
    controls.forEach(control => { control.disabled = value; });
    status.textContent = value ? "正在回答…" : "Enter 发送 · Shift + Enter 换行";
}

function scrollToLatest() {
    window.scrollTo(0, document.documentElement.scrollHeight);
}

async function ask(question) {
    if (pending || !question) return;
    welcome.hidden = true;
    addMessage("user", "你", question);
    input.value = "";
    setPending(true);
    scrollToLatest();
    try {
        const response = await fetch("/api/chat", {
            method: "POST",
            headers: {"Content-Type": "application/json"},
            body: JSON.stringify({question, history: history.slice(-8)})
        });
        const reply = await response.json();
        if (!response.ok) throw new Error(reply.error || "请求失败，请重试。");
        const mode = {
            model: "Java 知识助手",
            knowledge: "内置知识条目",
            unavailable: "本地模型未就绪"
        };
        const article = addMessage("assistant", mode[reply.mode] || "Java 知识助手", reply.answer, reply.sources);
        if (reply.mode !== "unavailable") {
            history.push({role: "user", content: question}, {role: "assistant", content: reply.answer.slice(0, 4000)});
            if (history.length > 8) history.splice(0, history.length - 8);
        }
        if (article.getBoundingClientRect().height > window.innerHeight / 2) {
            article.scrollIntoView({block: "start"});
        } else {
            scrollToLatest();
        }
    } catch (error) {
        addMessage("error", "回答失败", error.message || "请检查服务后重试。");
        if (!input.value.trim()) input.value = question;
        scrollToLatest();
    } finally {
        setPending(false);
    }
}

function reset() {
    history.length = 0;
    messages.replaceChildren();
    welcome.hidden = false;
    input.value = "";
    input.focus();
    window.scrollTo(0, 0);
}

form.addEventListener("submit", event => {
    event.preventDefault();
    ask(input.value.trim());
});
input.addEventListener("keydown", event => {
    if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
        event.preventDefault();
        form.requestSubmit();
    }
});
controls.forEach(button => button.addEventListener("click", () => {
    const question = button.dataset.question;
    if (question) {
        input.value = question;
        input.focus();
    } else {
        reset();
    }
}));
connection.addEventListener("click", refreshConnection);
refreshConnection();
