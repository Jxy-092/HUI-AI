"use strict";

const $ = id => document.getElementById(id);
const input = $("question");
const messages = $("messages");
const historyList = $("history-list");
const scrollArea = $("scroll-area");
const modeButtons = [...document.querySelectorAll("[data-assistant]")];
const authChannel = typeof BroadcastChannel === "function" ? new BroadcastChannel("java-agent-auth") : null;
const labels = {java: "Java 助手", general: "通用助手"};
const dateFormat = new Intl.DateTimeFormat("zh-CN", {month: "numeric", day: "numeric"});
let user = null;
let currentType = "java";
let sessions = {java: {turns: []}, general: {turns: []}};
let conversations = [];
let busy = false;
let registering = false;
let legacy = [];

async function request(path, body) {
    const headers = {};
    if (user) headers["X-Assistant-Account"] = user.username;
    const options = {headers};
    if (body !== undefined) {
        headers["Content-Type"] = "application/json";
        options.method = "POST";
        options.body = JSON.stringify(body);
    }
    const response = await fetch(path, options);
    if (!response.ok) {
        const data = await response.json().catch(() => ({}));
        const error = new Error(data.error || "请求失败，请重试。");
        error.status = response.status;
        throw error;
    }
    return response;
}

async function json(path, body) {
    const response = await request(path, body);
    return response.json();
}

function showNotice(message, error = false) {
    $("notice").hidden = !message;
    $("notice").textContent = message || "";
    $("notice").dataset.error = String(error);
}

function showAuth(error) {
    user = null;
    sessions = {java: {turns: []}, general: {turns: []}};
    conversations = [];
    messages.replaceChildren();
    historyList.replaceChildren();
    input.value = "";
    setSidebar(false);
    $("app-view").hidden = true;
    $("boot-state").hidden = true;
    $("auth-view").hidden = false;
    $("auth-form").reset();
    setAuthMode(false);
    if (error) authError(error);
}

function authError(message) {
    $("auth-error").textContent = message || "";
    $("auth-error").hidden = !message;
}

function setAuthMode(create) {
    registering = create;
    $("auth-title").textContent = create ? "创建账号" : "登录";
    $("auth-description").textContent = create ? "用户名使用字母、数字或下划线，密码至少 12 个字符。" : "登录后可查看你的历史对话。";
    $("auth-submit").textContent = create ? "创建并登录" : "登录";
    $("auth-toggle").textContent = create ? "返回登录" : "创建账号";
    $("password").autocomplete = create ? "new-password" : "current-password";
    $("password").minLength = create ? 12 : 0;
    $("password").value = "";
    authError();
}

function reportError(error) {
    if (error.status === 401) {
        showAuth(error.message);
    } else {
        showNotice(error.message || "请求失败，请重试。", true);
    }
}

async function refreshConnection() {
    const button = $("connection");
    button.dataset.state = "checking";
    $("connection-label").textContent = "正在检查模型";
    try {
        const config = await json("/api/config");
        button.dataset.state = config.modelReady ? "ready" : "offline";
        $("connection-label").textContent = config.modelReady ? "已检测到模型" : "未检测到模型";
        $("model-name").textContent = config.model;
        $("auth-toggle").hidden = !config.registrationEnabled;
    } catch {
        button.dataset.state = "offline";
        $("connection-label").textContent = "无法检查模型";
    }
}

function rememberSelection() {
    if (!user) return;
    try {
        sessionStorage.setItem("java-agent.active." + user.username, JSON.stringify({
            type: currentType, java: sessions.java.id, general: sessions.general.id
        }));
    } catch {
        // The saved conversations remain accessible from the sidebar.
    }
}

async function enterApp(account) {
    user = account;
    $("account-name").textContent = user.username;
    $("avatar").textContent = user.username.slice(0, 1).toUpperCase();
    $("boot-state").hidden = true;
    $("auth-view").hidden = true;
    $("app-view").hidden = false;
    showNotice();
    legacy = readLegacyConversations();
    $("import-history").hidden = legacy.length === 0;
    setBusy(true, "正在加载对话…");
    try {
        await refreshHistory();
        let selection;
        try {
            selection = JSON.parse(sessionStorage.getItem("java-agent.active." + user.username));
        } catch {
            selection = null;
        }
        currentType = selection?.type === "general" ? "general" : "java";
        const ids = Object.keys(sessions).filter(type => conversations.some(item => item.type === type && item.id === selection?.[type]));
        for (const type of ids) {
            const detail = await json("/api/conversations/" + selection[type]);
            sessions[type] = {id: detail.conversation.id, turns: detail.turns};
        }
    } catch (error) {
        reportError(error);
    } finally {
        setBusy(false);
        if (user) showConversation();
    }
}

function setBusy(value, message = "正在回答…") {
    busy = value;
    for (const control of [...modeButtons, $("send"), $("new-chat"), $("logout"), $("import-history")]) {
        control.disabled = value;
    }
    historyList.querySelectorAll("button").forEach(button => { button.disabled = value; });
    $("form-status").textContent = value ? message : "Enter 发送 · Shift + Enter 换行";
}

function setSidebar(open) {
    $("sidebar").dataset.open = String(open);
    $("history-toggle").setAttribute("aria-expanded", String(open));
}

function renderHistory() {
    const selected = sessions[currentType].id;
    $("history-empty").hidden = conversations.length !== 0;
    historyList.replaceChildren();
    for (const item of conversations) {
        const row = document.createElement("li");
        const button = document.createElement("button");
        button.type = "button";
        button.dataset.conversation = item.id;
        button.disabled = busy;
        if (item.id === selected) button.setAttribute("aria-current", "true");
        const title = document.createElement("span");
        title.className = "history-title";
        title.textContent = item.title;
        const meta = document.createElement("span");
        meta.className = "history-meta";
        meta.textContent = labels[item.type] + " · " + dateFormat.format(item.updatedAt);
        button.append(title, meta);
        row.append(button);
        historyList.append(row);
    }
}

async function refreshHistory() {
    conversations = await json("/api/conversations");
    renderHistory();
}

function addMessage(role, label) {
    const article = document.createElement("article");
    article.className = "message " + role;
    const title = document.createElement("div");
    title.className = "message-label";
    title.textContent = label;
    article.append(title);
    messages.append(article);
    return article;
}

function addText(article, text, className) {
    const block = document.createElement("p");
    if (className) block.className = className;
    block.textContent = text;
    article.append(block);
    return block;
}

function addAnswer(reply, type) {
    const sources = reply.sources || [];
    const title = reply.mode === "knowledge" ? "内置知识条目"
        : reply.mode === "unavailable" ? "模型回答未完成" : type === "java" && !sources.length ? "模型回答" : labels[type];
    const article = addMessage("assistant", title);
    reply.answer.split("```").forEach((part, index) => {
        if (index % 2 === 1) {
            const pre = document.createElement("pre");
            const code = document.createElement("code");
            code.textContent = part.replace(/^[\w+-]*\r?\n/, "").trimEnd();
            pre.append(code);
            article.append(pre);
        } else if (part.trim()) {
            addText(article, part.trim());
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
    if (reply.modelError) addText(article, reply.modelError, "model-error");
}

function renderConversation() {
    const {turns} = sessions[currentType];
    messages.replaceChildren();
    $("welcome").hidden = turns.length > 0;
    for (const turn of turns) {
        addText(addMessage("user", "你"), turn.question);
        if (turn.reply) {
            addAnswer(turn.reply, currentType);
        } else {
            addText(addMessage("assistant", labels[currentType]), "这条问题暂无已保存的回答。");
        }
    }
    scrollArea.scrollTop = scrollArea.scrollHeight;
}

function showConversation() {
    const javaMode = currentType === "java";
    modeButtons.forEach(button => button.setAttribute("aria-pressed", String(button.dataset.assistant === currentType)));
    $("java-suggestions").hidden = !javaMode;
    $("general-suggestions").hidden = javaMode;
    $("welcome-title").textContent = javaMode ? "今天想学点什么？" : "今天想聊点什么？";
    $("welcome-description").textContent = javaMode ? "提问 Java 原理、贴一段代码，或者从下面挑一个知识点开始。"
        : "可以请助手起草文字、制定学习计划，或回答日常知识问题。";
    input.placeholder = javaMode ? "输入 Java 问题…" : "输入你的问题…";
    input.value = sessions[currentType].draft || "";
    renderConversation();
    renderHistory();
    rememberSelection();
}

async function openConversation(id) {
    if (busy) return;
    setBusy(true, "正在加载对话…");
    showNotice();
    try {
        const {conversation, turns} = await json("/api/conversations/" + id);
        sessions[currentType].draft = input.value;
        const previous = sessions[conversation.type];
        sessions[conversation.type] = {id, turns, draft: previous.id === id ? previous.draft : ""};
        currentType = conversation.type;
        setSidebar(false);
        showConversation();
    } catch (error) {
        reportError(error);
    } finally {
        setBusy(false);
    }
}

async function consume(response, onEvent) {
    if (!response.body) throw new Error("当前浏览器无法读取流式回复，请更新浏览器。");
    const reader = response.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buffer = "";
    try {
        while (true) {
            const {value, done} = await reader.read();
            buffer += decoder.decode(value, {stream: !done});
            let newline;
            while ((newline = buffer.indexOf("\n")) !== -1) {
                const line = buffer.slice(0, newline);
                buffer = buffer.slice(newline + 1);
                if (line.trim()) onEvent(JSON.parse(line));
            }
            if (done) {
                if (buffer.trim()) onEvent(JSON.parse(buffer));
                return;
            }
        }
    } finally {
        reader.releaseLock();
    }
}

async function ask(question) {
    if (busy || !question || !user) return;
    const type = currentType;
    const session = sessions[type];
    const requestId = crypto.randomUUID();
    const pending = {id: requestId, question, reply: null};
    let finished = false;
    let started = false;
    let streamed = "";
    let unsaved = null;

    showNotice();
    setBusy(true);
    session.draft = "";
    input.value = "";
    $("welcome").hidden = true;
    addText(addMessage("user", "你"), question);
    const responseView = addMessage("assistant", labels[type]);
    const live = document.createTextNode("");
    addText(responseView, "", "stream-text").append(live);
    scrollArea.scrollTop = scrollArea.scrollHeight;
    try {
        const response = await request("/api/chat", {question, assistantType: type, conversationId: session.id, requestId});
        await consume(response, event => {
            if (event.type === "start") {
                started = true;
                session.id = event.conversation.id;
                session.turns.push(event.turn);
                rememberSelection();
            } else if (event.type === "delta") {
                const nearEnd = scrollArea.scrollHeight - scrollArea.scrollTop - scrollArea.clientHeight < 115;
                streamed += event.content;
                live.appendData(event.content);
                if (nearEnd) scrollArea.scrollTop = scrollArea.scrollHeight;
            } else if (event.type === "done") {
                finished = true;
                session.turns[session.turns.length - 1] = event.turn;
            } else if (event.type === "error") {
                finished = true;
                unsaved = event.answer;
                showNotice(event.message, true);
            }
        });
        if (!finished) throw new Error("连接中断。可以在历史对话中重新打开这条消息。");
        if (session.turns.at(-1)?.reply?.mode === "unavailable" && !input.value.trim()) input.value = question;
    } catch (error) {
        if (error.status === 401) {
            reportError(error);
        } else {
            showNotice(error.message || "连接中断。", true);
            if (!started) session.turns.push(pending);
            if (streamed) unsaved = {answer: streamed, mode: "unavailable", sources: []};
            if (!input.value.trim()) input.value = question;
        }
    } finally {
        if (user) {
            renderConversation();
            if (unsaved) {
                const last = messages.lastElementChild;
                if (last) last.remove();
                addAnswer(unsaved, type);
                scrollArea.scrollTop = scrollArea.scrollHeight;
            }
            try {
                if (started) await refreshHistory();
            } catch (error) {
                reportError(error);
            }
        }
        setBusy(false);
    }
}

async function importHistory() {
    if (busy || !legacy.length) return;
    if (!window.confirm("将此浏览器中的 " + legacy.length + " 个旧对话导入账号 " + user.username + "？")) return;
    setBusy(true, "正在导入旧对话…");
    showNotice();
    try {
        for (const group of legacy) {
            const {turns, ...reference} = group;
            for (let index = 0; index < turns.length; index += 3) {
                await json("/api/conversations/import", {...reference, turns: turns.slice(index, index + 3)});
            }
        }
        await refreshHistory();
        showNotice("已将旧对话导入当前账号。");
    } catch (error) {
        reportError(error);
    } finally {
        setBusy(false);
    }
}

$("auth-toggle").addEventListener("click", () => setAuthMode(!registering));
$("auth-form").addEventListener("submit", async event => {
    event.preventDefault();
    authError();
    $("auth-submit").disabled = true;
    $("auth-toggle").disabled = true;
    const credentials = {username: $("username").value, password: $("password").value};
    try {
        const account = await json(registering ? "/api/auth/register" : "/api/auth/login", credentials);
        $("auth-form").reset();
        authChannel?.postMessage("session-changed");
        await enterApp(account);
    } catch (error) {
        authError(error.message);
    } finally {
        $("auth-submit").disabled = false;
        $("auth-toggle").disabled = false;
    }
});
$("logout").addEventListener("click", async () => {
    if (busy) return;
    setBusy(true);
    try {
        await json("/api/auth/logout", {});
        showAuth();
        authChannel?.postMessage("session-changed");
    } catch (error) {
        reportError(error);
    } finally {
        setBusy(false);
    }
});
if (authChannel) authChannel.onmessage = () => window.location.reload();
$("connection").addEventListener("click", refreshConnection);
$("history-toggle").addEventListener("click", () => setSidebar($("history-toggle").getAttribute("aria-expanded") !== "true"));
$("import-history").addEventListener("click", importHistory);
historyList.addEventListener("click", event => {
    const button = event.target.closest("[data-conversation]");
    if (button) openConversation(button.dataset.conversation);
});
$("new-chat").addEventListener("click", () => {
    if (busy) return;
    sessions[currentType] = {turns: []};
    showNotice();
    showConversation();
    setSidebar(false);
    input.focus();
});
modeButtons.forEach(button => button.addEventListener("click", () => {
    if (busy || button.dataset.assistant === currentType) return;
    sessions[currentType].draft = input.value;
    currentType = button.dataset.assistant;
    showNotice();
    showConversation();
}));
document.querySelectorAll("[data-question]").forEach(button => button.addEventListener("click", () => {
    if (busy) return;
    input.value = button.dataset.question;
    input.focus();
}));
$("chat-form").addEventListener("submit", event => {
    event.preventDefault();
    ask(input.value.trim());
});
input.addEventListener("keydown", event => {
    if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
        event.preventDefault();
        $("chat-form").requestSubmit();
    }
});
refreshConnection();
json("/api/auth/me").then(enterApp).catch(error => showAuth(error.status === 401 ? null : error.message));
