"use strict";

const form = document.querySelector("#chat-form");
const input = document.querySelector("#question");
const questionLabel = document.querySelector("#question-label");
const send = document.querySelector("#send");
const status = document.querySelector("#form-status");
const topics = document.querySelector("#java-topics");
const connection = document.querySelector("#connection");
const connectionLabel = document.querySelector("#connection-label");
const modelName = document.querySelector("#model-name");
const historyPanel = document.querySelector("#conversation-history");
const historyList = document.querySelector("#history-list");
const historyEmpty = document.querySelector("#history-empty");
const storageWarning = document.querySelector("#storage-warning");
const mobile = window.matchMedia("(max-width: 735px)");
const assistantButtons = [...document.querySelectorAll("[data-assistant]")];
const controls = [...assistantButtons, ...document.querySelectorAll("[data-question], #new-chat, #mobile-reset")];
const sessions = {};
for (const button of assistantButtons) {
    const type = button.dataset.assistant;
    const panel = document.getElementById(type + "-chat");
    sessions[type] = {panel, welcome: panel.querySelector(".welcome"), messages: panel.querySelector(".messages"), id: null, draft: ""};
}
let assistantType = "java";
let pending = false;
const selectionKey = "java-agent.active-chats.v1";
const historyDateFormat = new Intl.DateTimeFormat("zh-CN", {year: "numeric", month: "numeric", day: "numeric"});
const assistantLabels = {java: "Java 助手", general: "通用助手"};

function addMessage(container, role, label, content, sources = []) {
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
            if (!source || !/^https:\/\//.test(source.url)) continue;
            const link = document.createElement("a");
            link.href = source.url;
            link.textContent = source.title;
            link.target = "_blank";
            link.rel = "noopener noreferrer";
            links.append(link);
        }
        article.append(links);
    }
    container.append(article);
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
        connectionLabel.textContent = config.modelReady ? "已检测到本地模型" : "未检测到本地模型";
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
    historyList.querySelectorAll("button").forEach(button => { button.disabled = value; });
    status.textContent = value ? "正在回答…" : "Enter 发送 · Shift + Enter 换行";
}

function scrollToLatest() {
    window.scrollTo(0, document.documentElement.scrollHeight);
}

function renderHistory() {
    const conversations = conversationStore.list();
    const focusedId = historyList.contains(document.activeElement) ? document.activeElement.dataset.conversation : null;
    historyList.replaceChildren();
    historyEmpty.hidden = conversations.length > 0;
    for (const conversation of conversations) {
        const first = conversation.turns[0];
        const last = conversation.turns.at(-1);
        const row = document.createElement("li");
        const button = document.createElement("button");
        button.type = "button";
        button.disabled = pending;
        button.dataset.conversation = conversation.id;
        if (conversation.id === sessions[assistantType].id) button.setAttribute("aria-current", "true");
        const title = document.createElement("span");
        title.className = "history-title";
        title.textContent = first.question.replace(/\s+/g, " ").trim();
        const meta = document.createElement("span");
        meta.className = "history-meta";
        meta.textContent = assistantLabels[conversation.type] + " · " + historyDateFormat.format(last.time);
        button.append(title, meta);
        row.append(button);
        historyList.append(row);
        if (conversation.id === focusedId && !pending) button.focus({preventScroll: true});
    }
}

function addReply(messages, reply) {
    const article = addMessage(messages, reply.role, reply.label, reply.content, reply.sources || []);
    if (reply.modelError) {
        const details = document.createElement("p");
        details.className = "model-error";
        details.textContent = reply.modelError;
        article.append(details);
    }
    return article;
}

function renderConversation() {
    const session = sessions[assistantType];
    const turns = conversationStore.get(session.id)?.turns || [];
    session.messages.replaceChildren();
    session.welcome.hidden = turns.length > 0;
    for (const turn of turns) {
        addMessage(session.messages, "user", "你", turn.question);
        if (turn.reply) addReply(session.messages, turn.reply);
    }
}

function saveSelection() {
    try {
        sessionStorage.setItem(selectionKey, JSON.stringify({type: assistantType, java: sessions.java.id, general: sessions.general.id}));
    } catch {
        // History entries can still be opened manually.
    }
}

async function ask(question) {
    if (pending || !question) return;
    const type = assistantType;
    const session = sessions[type];
    const {welcome, messages} = session;
    const turns = conversationStore.get(session.id)?.turns || [];
    const history = turns.filter(turn => turn.reply?.includeInContext).slice(-4).flatMap(turn => [
        {role: "user", content: turn.question},
        {role: "assistant", content: turn.reply.content.slice(0, 4000)}
    ]);
    if (!session.id) session.id = crypto.randomUUID();
    const turn = {id: crypto.randomUUID(), conversationId: session.id, type, time: Date.now(), question, reply: null};
    welcome.hidden = true;
    addMessage(messages, "user", "你", question);
    input.value = "";
    setPending(true);
    const questionSaved = conversationStore.save(turn);
    storageWarning.hidden = storageWarning.hidden && questionSaved;
    saveSelection();
    renderHistory();
    scrollToLatest();
    try {
        const response = await fetch("/api/chat", {
            method: "POST",
            headers: {"Content-Type": "application/json"},
            body: JSON.stringify({question, assistantType: type, history})
        });
        const reply = await response.json();
        if (!response.ok) throw new Error(reply.error || "请求失败，请重试。");
        const modelLabel = type === "general" ? "通用助手" : reply.sources.length ? "Java 知识助手" : "模型回答";
        const mode = {
            model: modelLabel,
            knowledge: "内置知识条目",
            unavailable: "模型回答失败"
        };
        turn.reply = {role: "assistant", label: mode[reply.mode] || modelLabel, content: reply.answer,
            sources: reply.sources, modelError: reply.modelError, includeInContext: reply.mode !== "unavailable"};
        const article = addReply(messages, turn.reply);
        if (reply.mode === "unavailable") {
            if (!input.value.trim()) input.value = question;
        }
        if (article.getBoundingClientRect().height > window.innerHeight / 2) {
            article.scrollIntoView({block: "start"});
        } else {
            scrollToLatest();
        }
    } catch (error) {
        turn.reply = {role: "error", label: "回答失败", content: error.message || "请检查服务后重试。"};
        addReply(messages, turn.reply);
        if (!input.value.trim()) input.value = question;
        scrollToLatest();
    } finally {
        const replySaved = conversationStore.save(turn);
        storageWarning.hidden = storageWarning.hidden && replySaved;
        setPending(false);
    }
}

function showAssistant(type) {
    assistantType = type;
    const session = sessions[type];
    for (const [key, item] of Object.entries(sessions)) item.panel.hidden = key !== type;
    assistantButtons.forEach(button => {
        button.setAttribute("aria-pressed", String(button.dataset.assistant === type));
    });
    const javaMode = type === "java";
    topics.hidden = !javaMode;
    questionLabel.textContent = javaMode ? "Java 问题" : "通用问题";
    input.placeholder = javaMode ? "输入你的 Java 问题…" : "输入你的问题…";
    input.value = session.draft;
    renderConversation();
    renderHistory();
    saveSelection();
    if (session.messages.childElementCount) {
        scrollToLatest();
    } else {
        window.scrollTo(0, 0);
    }
}

function switchAssistant(type) {
    if (type === assistantType || pending) return;
    sessions[assistantType].draft = input.value;
    showAssistant(type);
}

function reset() {
    const session = sessions[assistantType];
    session.id = null;
    session.draft = "";
    showAssistant(assistantType);
    input.focus();
}

historyList.addEventListener("click", event => {
    const button = event.target.closest("[data-conversation]");
    if (!button || pending) return;
    const conversation = conversationStore.get(button.dataset.conversation);
    if (!conversation) return;
    sessions[assistantType].draft = input.value;
    const session = sessions[conversation.type];
    if (session.id !== conversation.id) session.draft = "";
    session.id = conversation.id;
    if (mobile.matches) historyPanel.open = false;
    showAssistant(conversation.type);
});

conversationStore.onChange(id => {
    renderHistory();
    if (sessions[assistantType].id === id) renderConversation();
});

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
    if (button.dataset.assistant) {
        switchAssistant(button.dataset.assistant);
    } else if (question) {
        input.value = question;
        input.focus();
    } else {
        reset();
    }
}));
connection.addEventListener("click", refreshConnection);
historyPanel.open = !mobile.matches;
try {
    const selection = JSON.parse(sessionStorage.getItem(selectionKey));
    for (const type of Object.keys(sessions)) {
        if (conversationStore.get(selection?.[type])?.type === type) sessions[type].id = selection[type];
    }
    if (selection?.type === "general") assistantType = "general";
} catch {
    // The history list remains available when there is no saved selection.
}
showAssistant(assistantType);
refreshConnection();
