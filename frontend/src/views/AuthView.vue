<script setup>
import { ref } from "vue";
import { json } from "../api.js";

const props = defineProps({
    initialError: {type: String, default: ""},
    registrationEnabled: Boolean
});
const emit = defineEmits(["authenticated"]);
const username = ref("");
const password = ref("");
const registering = ref(false);
const busy = ref(false);
const error = ref(props.initialError);

function toggle() {
    registering.value = !registering.value;
    password.value = "";
    error.value = "";
}

async function submit() {
    if (busy.value) return;
    busy.value = true;
    error.value = "";
    try {
        const account = await json(registering.value ? "/api/auth/register" : "/api/auth/login", {
            username: username.value, password: password.value
        });
        password.value = "";
        emit("authenticated", account);
    } catch (failure) {
        error.value = failure.message || "登录失败，请重试。";
    } finally {
        busy.value = false;
    }
}
</script>

<template>
    <main class="auth-view">
        <section class="auth-card" aria-labelledby="auth-title">
            <div class="brand"><span class="brand-mark" aria-hidden="true">J</span><span>Java 知识助手</span></div>
            <h1 id="auth-title">{{ registering ? "创建账号" : "登录" }}</h1>
            <p>{{ registering ? "用户名使用字母、数字或下划线，密码至少 12 个字符。" : "登录后可查看你的历史对话。" }}</p>
            <form class="auth-form" @submit.prevent="submit">
                <label for="username">用户名</label>
                <input id="username" v-model="username" autocomplete="username" autocapitalize="none" autocorrect="off" spellcheck="false" minlength="3" maxlength="32" required>
                <label for="password">密码</label>
                <input id="password" v-model="password" type="password" :autocomplete="registering ? 'new-password' : 'current-password'"
                    :minlength="registering ? 12 : undefined" maxlength="128" required>
                <p v-if="error" class="form-error" role="alert">{{ error }}</p>
                <button class="primary" type="submit" :disabled="busy">{{ registering ? "创建并登录" : "登录" }}</button>
            </form>
            <button v-if="registrationEnabled" class="text-button" type="button" :disabled="busy" @click="toggle">
                {{ registering ? "返回登录" : "创建账号" }}
            </button>
        </section>
    </main>
</template>
