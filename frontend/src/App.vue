<script setup>
import { onBeforeUnmount, onMounted, ref } from "vue";
import { json } from "./api.js";
import AuthView from "./views/AuthView.vue";
import ChatView from "./views/ChatView.vue";
import ShareView from "./views/ShareView.vue";

const shareToken = new URLSearchParams(window.location.search).get("share");
const account = ref(null);
const booting = ref(true);
const loginError = ref("");
const config = ref({model: "", registrationEnabled: false, state: "checking"});
const channel = shareToken === null && typeof BroadcastChannel === "function" ? new BroadcastChannel("java-agent-auth") : null;

async function refreshModel() {
    config.value = {...config.value, state: "checking"};
    try {
        const details = await json("/api/config");
        config.value = {...details, state: details.modelReady ? "ready" : "offline"};
    } catch {
        config.value = {...config.value, state: "failed"};
    }
}

function authenticated(user) {
    loginError.value = "";
    account.value = user;
    channel?.postMessage("session-changed");
}

function signedOut() {
    account.value = null;
    channel?.postMessage("session-changed");
}

function expired(error) {
    loginError.value = error?.message || "请重新登录。";
    account.value = null;
}

onMounted(async () => {
    if (shareToken !== null) return;
    if (channel) channel.onmessage = () => window.location.reload();
    refreshModel();
    try {
        account.value = await json("/api/auth/me");
    } catch (error) {
        if (error.status !== 401) loginError.value = error.message;
    } finally {
        booting.value = false;
    }
});

onBeforeUnmount(() => channel?.close());
</script>

<template>
    <ShareView v-if="shareToken !== null" :token="shareToken" />
    <div v-else-if="booting" class="boot-state" role="status">正在打开 Java 知识助手…</div>
    <ChatView v-else-if="account" :key="account.username" :account="account" :config="config"
        @logout="signedOut" @expired="expired" @refresh-model="refreshModel" />
    <AuthView v-else :initial-error="loginError" :registration-enabled="config.registrationEnabled"
        @authenticated="authenticated" />
</template>
