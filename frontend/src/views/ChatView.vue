<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from "vue";
import { consume, json, request } from "../api.js";
import { readLegacyConversations } from "../conversation-store.js";
import ChatMessage from "../components/ChatMessage.vue";
import ConversationAnswer from "../components/ConversationAnswer.vue";
import KnowledgeView from "./KnowledgeView.vue";
import ConversationSidebar from "../components/ConversationSidebar.vue";

const props = defineProps({
    account: {type: Object, required: true},
    config: {type: Object, required: true}
});
const emit = defineEmits(["logout", "expired", "refresh-model"]);
const labels = {java: "Java 助手", general: "通用助手"};
const suggestions = {
    java: [
        ["集合与数据结构", "比较 ArrayList 和 LinkedList", "ArrayList 和 LinkedList 有什么区别？"],
        ["并发与线程池", "理解 volatile 和原子性", "为什么 volatile 不能保证 count++ 的原子性？"],
        ["Java 8 Stream", "用代码示例练习筛选与收集", "Java 8 怎么用 Stream 过滤列表？给我一个例子。"],
        ["Spring 事务", "排查注解失效的常见原因", "Spring @Transactional 在什么情况下会失效？"]
    ],
    general: [
        ["写一份开发周报", "整理进度、风险和下周安排", "帮我起草一份开发周报模板。"],
        ["制定学习计划", "把目标拆成每天的练习", "帮我安排一周的 Java 学习计划。"]
    ]
};
const connectionLabels = {checking: "正在检查模型", ready: "已检测到模型", offline: "未检测到模型", failed: "无法检查模型"};
const providerLabels = {ollama: "Ollama", openai: "OpenAI", deepseek: "DeepSeek", compatible: "兼容接口"};
const cloudModel = computed(() => Boolean(props.config.provider) && props.config.provider !== "ollama");
const connectionLabel = computed(() => {
    if (cloudModel.value && props.config.state === "ready") return "云端模型已配置";
    if (cloudModel.value && props.config.state === "offline") return "云端模型待配置";
    return connectionLabels[props.config.state];
});
const modelLabel = computed(() => [providerLabels[props.config.provider], props.config.model].filter(Boolean).join(" · "));
const activeType = ref("java");
const sessions = reactive({java: {turns: [], draft: ""}, general: {turns: [], draft: ""}});
const current = computed(() => sessions[activeType.value]);
const conversations = ref([]);
const status = ref("");
const managing = ref(false);
const bases = ref([]);
const selectedBase = ref("");
const enabledBases = computed(() => bases.value.filter(item => item.enabled));

function setBases(items) {
    bases.value = items;
    if (!enabledBases.value.some(item => item.id === selectedBase.value)) selectedBase.value = "";
}

function openKnowledge() {
    sidebarOpen.value = false;
    managing.value = true;
}
const notice = ref(null);
const live = ref(null);
const sidebarOpen = ref(false);
const historyButton = ref(null);
const mobile = window.matchMedia("(max-width: 730px)");
const compact = ref(mobile.matches);

function changeWidth() {
    compact.value = mobile.matches;
    sidebarOpen.value = false;
}

function toggleHistory() {
    sidebarOpen.value = !sidebarOpen.value;
    nextTick(() => {
        if (sidebarOpen.value) document.querySelector("#sidebar .drawer-close")?.focus();
        else historyButton.value?.focus();
    });
}

mobile.addEventListener("change", changeWidth);
onBeforeUnmount(() => mobile.removeEventListener("change", changeWidth));
const scrollArea = ref(null);
const questionInput = ref(null);
const legacy = readLegacyConversations();
const selectionKey = "java-agent.active." + props.account.username;

function authenticatedJson(path, body) {
    return json(path, body, props.account.username);
}

function handleError(error) {
    if (error.status === 401) {
        emit("expired", error);
    } else {
        notice.value = {message: error.message || "请求失败，请重试。", error: true};
    }
}

function rememberSelection() {
    try {
        sessionStorage.setItem(selectionKey, JSON.stringify({type: activeType.value, java: sessions.java.id, general: sessions.general.id}));
    } catch {
        // Conversation history remains available from MySQL.
    }
}

function scrollToLatest(force = false) {
    const viewport = scrollArea.value;
    if (!viewport) return;
    if (force || viewport.scrollHeight - viewport.scrollTop - viewport.clientHeight < 115) {
        nextTick(() => { viewport.scrollTop = viewport.scrollHeight; });
    }
}

async function refreshHistory() {
    conversations.value = await authenticatedJson("/api/conversations");
}

function assign(detail) {
    const item = detail.conversation;
    const previous = sessions[item.type];
    sessions[item.type] = {id: item.id, turns: detail.turns, draft: previous.id === item.id ? previous.draft : ""};
}

onMounted(async () => {
    status.value = "正在加载对话…";
    try {
        await refreshHistory();
        try {
            setBases(await authenticatedJson("/api/knowledge"));
        } catch (error) {
            handleError(error);
        }
        let selection = null;
        try {
            selection = JSON.parse(sessionStorage.getItem(selectionKey));
        } catch {
            // The user can pick a conversation from the sidebar.
        }
        activeType.value = selection?.type === "general" ? "general" : "java";
        for (const type of Object.keys(sessions)) {
            const id = selection?.[type];
            if (conversations.value.some(item => item.type === type && item.id === id)) {
                assign(await authenticatedJson("/api/conversations/" + id));
            }
        }
        scrollToLatest(true);
    } catch (error) {
        handleError(error);
    } finally {
        status.value = "";
    }
});

async function openConversation(id) {
    if (status.value) return;
    status.value = "正在加载对话…";
    notice.value = null;
    try {
        const detail = await authenticatedJson("/api/conversations/" + id);
        assign(detail);
        activeType.value = detail.conversation.type;
        sidebarOpen.value = false;
        rememberSelection();
        scrollToLatest(true);
    } catch (error) {
        handleError(error);
    } finally {
        status.value = "";
    }
}

function selectAssistant(type) {
    if (status.value || type === activeType.value) return;
    activeType.value = type;
    notice.value = null;
    rememberSelection();
    scrollToLatest(true);
}

function newConversation() {
    if (status.value) return;
    sessions[activeType.value] = {turns: [], draft: ""};
    sidebarOpen.value = false;
    notice.value = null;
    rememberSelection();
    questionInput.value?.focus();
}

function fillQuestion(question) {
    current.value.draft = question;
    questionInput.value?.focus();
}

function applyFeedback(turn, version, value) {
    const answer = version === 1 ? turn : turn.revisions?.find(revision => revision.version === version);
    if (answer) answer.feedback = value;
}

function updateRevision(turn, version, reply, time) {
    const revisions = turn.revisions ||= [];
    const existing = revisions.find(item => item.version === version);
    if (existing) {
        existing.reply = reply;
    } else {
        revisions.push({version, reply, time});
        revisions.sort((first, second) => first.version - second.version);
    }
}

function ask() {
    return generate(current.value.draft.trim());
}

function retry(turn) {
    return generate(turn.question, turn);
}

async function stopAnswer() {
    const pending = live.value;
    if (!pending || pending.stopping) return;
    pending.stopping = true;
    if (!pending.streamId) return;
    try {
        await authenticatedJson("/api/chat/" + pending.streamId + "/stop", {});
    } catch (error) {
        if (live.value !== pending) return;
        pending.stopping = false;
        handleError(error);
    }
}

async function generate(question, original = null) {
    if (status.value || !question) return;
    const session = current.value;
    const requestId = crypto.randomUUID();
    let finished = false;
    let streamedTurn = null;

    live.value = {question, id: original?.id || requestId, text: "", started: Boolean(original), stopping: false, streamId: null};
    if (!original) session.draft = "";
    notice.value = null;
    status.value = original ? "正在重新生成…" : "正在回答…";
    if (!original) scrollToLatest(true);

    const path = original ? "/api/conversations/" + session.id + "/turns/" + original.id + "/retry" : "/api/chat";
    const body = original ? {requestId} : {question, assistantType: activeType.value, conversationId: session.id, requestId};
    if (selectedBase.value) body.knowledgeBaseId = selectedBase.value;
    try {
        const response = await request(path, body, props.account.username);
        await consume(response, event => {
            if (event.type === "start") {
                live.value.started = true;
                live.value.streamId = event.streamId;
                if (live.value.stopping && event.streamId) {
                    live.value.stopping = false;
                    stopAnswer();
                }
                streamedTurn = event.turn;
                session.id = event.conversation.id;
                if (!original) session.turns.push(event.turn);
                rememberSelection();
            } else if (event.type === "delta") {
                live.value.text += event.content;
            } else if (event.type === "done" || event.type === "error") {
                finished = true;
                if (event.turn?.reply?.mode === "stopped") questionInput.value?.focus();
                if (event.type === "error") notice.value = {message: event.message, error: true};
                const turn = event.turn || {...streamedTurn, reply: event.answer || null};
                if (original) {
                    updateRevision(original, turn.version, turn.reply, turn.time);
                } else {
                    session.turns[session.turns.length - 1] = turn;
                    if (turn.reply?.mode === "unavailable" && !session.draft.trim()) session.draft = question;
                }
            }
            if (!original) scrollToLatest();
        });
        if (!finished) throw new Error("连接中断，可以从历史对话重新打开这条消息。");
    } catch (error) {
        if (streamedTurn && live.value.text) {
            const partial = {answer: live.value.text, mode: "unavailable", sources: []};
            if (original) {
                updateRevision(original, streamedTurn.version, partial, streamedTurn.time);
            } else {
                session.turns.at(-1).reply = partial;
            }
        }
        if (!original && !session.draft.trim()) session.draft = question;
        handleError(error);
    } finally {
        live.value = null;
        try {
            if (streamedTurn) await refreshHistory();
        } catch (error) {
            handleError(error);
        }
        status.value = "";
    }
}

async function importHistory() {
    if (status.value || !legacy.length) return;
    if (!window.confirm("将此浏览器中的 " + legacy.length + " 个旧对话导入账号 " + props.account.username + "？")) return;
    status.value = "正在导入旧对话…";
    notice.value = null;
    try {
        for (const group of legacy) {
            const {turns, ...reference} = group;
            for (let index = 0; index < turns.length; index += 3) {
                await authenticatedJson("/api/conversations/import", {...reference, turns: turns.slice(index, index + 3)});
            }
        }
        await refreshHistory();
        notice.value = {message: "已将旧对话导入当前账号。", error: false};
    } catch (error) {
        handleError(error);
    } finally {
        status.value = "";
    }
}

async function logout() {
    if (status.value) return;
    status.value = "正在退出…";
    try {
        await authenticatedJson("/api/auth/logout", {});
        emit("logout");
    } catch (error) {
        handleError(error);
    } finally {
        status.value = "";
    }
}

function handleEnter(event) {
    if (!compact.value && !event.shiftKey && !event.isComposing) {
        event.preventDefault();
        ask();
    }
}
</script>

<template>
    <KnowledgeView v-if="managing" :username="account.username" :initial-id="selectedBase" @bases="setBases"
        @back="managing = false" @choose="id => { selectedBase = id; managing = false; }" @expired="handleError" />
    <div v-else class="layout" @keydown.esc="sidebarOpen && toggleHistory()">
        <div v-if="sidebarOpen" class="drawer-shade" aria-hidden="true" @click="toggleHistory"></div>
        <ConversationSidebar :account="account" :conversations="conversations" :current-id="current.id"
            :sidebar-open="sidebarOpen" :import-available="legacy.length > 0" :busy="Boolean(status)"
            @knowledge="openKnowledge" @close="toggleHistory" @new-chat="newConversation" @open="openConversation" @import="importHistory" @logout="logout" />
        <main class="workspace" :inert="sidebarOpen || undefined">
            <header class="workspace-header">
                <button ref="historyButton" class="mobile-history" type="button" aria-controls="sidebar" :aria-expanded="sidebarOpen"
                    @click="toggleHistory">历史</button>
                <div class="assistant-switch" role="group" aria-label="助手模式">
                    <button v-for="(label, type) in labels" :key="type" type="button" :aria-pressed="activeType === type"
                        :disabled="Boolean(status)" @click="selectAssistant(type)">{{ label }}</button>
                </div>
                <button class="connection" type="button" :data-state="config.state"
                    :title="modelLabel ? modelLabel + '，点击刷新模型状态' : '点击刷新模型状态'"
                    @click="emit('refresh-model')">
                    <span class="status-dot" aria-hidden="true"></span><span id="connection-label">{{ connectionLabel }}</span>
                    <small v-if="modelLabel">{{ modelLabel }}</small>
                </button>
            </header>
            <div v-if="notice" class="notice" role="status" :data-error="String(notice.error)">{{ notice.message }}</div>
            <section ref="scrollArea" class="scroll-area" aria-label="聊天内容">
                <div class="conversation">
                    <div v-if="!current.turns.length && !live" class="welcome">
                        <h1>{{ activeType === "java" ? "今天想学点什么？" : "今天想聊点什么？" }}</h1>
                        <p>{{ activeType === "java" ? "提问 Java 原理、贴一段代码，或者从下面挑一个知识点开始。"
                            : "可以请助手起草文字、制定学习计划，或回答日常知识问题。" }}</p>
                        <div class="suggestions">
                            <button v-for="[title, description, question] in suggestions[activeType]" :key="title"
                                type="button" :disabled="Boolean(status)" @click="fillQuestion(question)">
                                <strong>{{ title }}</strong><span>{{ description }}</span>
                            </button>
                        </div>
                    </div>
                    <div class="messages" role="log" aria-live="polite" aria-label="对话消息">
                        <template v-for="turn in current.turns" :key="turn.id">
                            <ChatMessage :question="turn.question" />
                            <ConversationAnswer :turn="turn" :type="activeType" :conversation-id="current.id"
                                :username="account.username" :live="live?.id === turn.id ? live : null" :disabled="Boolean(status)"
                                @retry="retry(turn)" @feedback="(version, value) => applyFeedback(turn, version, value)"
                                @error="handleError" />
                        </template>
                        <template v-if="live && !live.started">
                            <ChatMessage :question="live.question" />
                            <ChatMessage :type="activeType" :text="live.text" streaming />
                        </template>
                    </div>
                </div>
            </section>
            <form class="composer" @submit.prevent="ask">
                <label class="sr-only" for="question">问题</label>
                <textarea id="question" ref="questionInput" v-model="current.draft" rows="2" maxlength="2000"
                    :placeholder="activeType === 'java' ? '输入 Java 问题…' : '输入你的问题…'" required @keydown.enter="handleEnter"></textarea>
                <small v-if="selectedBase && cloudModel" class="kb-warning">命中的私有资料会发送至 {{ modelLabel }}</small>
                <div class="composer-footer">
                    <span role="status">{{ live?.stopping ? "正在停止…" : status || (compact ? "回车换行" : "Enter 发送 · Shift + Enter 换行") }}</span>
                    <button v-if="live" class="primary stop-answer" type="button" :disabled="live.stopping" @click="stopAnswer">
                        <span aria-hidden="true">■</span> 停止回答
                    </button>
                    <button v-else class="primary" type="submit" :disabled="Boolean(status)">发送 <span aria-hidden="true">↑</span></button>
                </div>
            </form>
        </main>
    </div>
</template>
