<script setup>
import { onMounted, ref } from "vue";
import { json } from "../api.js";
import ChatMessage from "../components/ChatMessage.vue";

const props = defineProps({token: {type: String, required: true}});
const item = ref(null);
const error = ref("");
const loading = ref(true);

onMounted(async () => {
    try {
        if (!/^[A-Za-z0-9_-]{43}$/.test(props.token)) throw new Error("链接已撤销或不存在。");
        item.value = await json("/api/shares/" + props.token);
    } catch (failure) {
        error.value = failure.message || "无法打开分享内容。";
    } finally {
        loading.value = false;
    }
});
</script>

<template>
    <main class="shared-view">
        <header>
            <h1>分享的问答</h1>
            <a href="/">打开知识助手</a>
        </header>
        <p v-if="loading" role="status">正在加载分享内容…</p>
        <p v-else-if="error" role="alert">{{ error }}</p>
        <div v-else-if="item" class="messages">
            <ChatMessage :question="item.question" />
            <ChatMessage :reply="item.reply" :type="item.type" />
        </div>
    </main>
</template>
