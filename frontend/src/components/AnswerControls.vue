<script setup>
import { computed, ref } from "vue";
import { json } from "../api.js";
import { copyText } from "../clipboard.js";

const props = defineProps({
    conversationId: {type: String, required: true},
    turnId: {type: String, required: true},
    username: {type: String, required: true},
    version: {type: Number, required: true},
    reply: {type: Object, default: null},
    feedback: {type: Object, default: null},
    disabled: Boolean
});
const emit = defineEmits(["feedback", "retry", "error"]);
const busy = ref(false);
const notice = ref("");
const feedbackDialog = ref(null);
const shareDialog = ref(null);
const note = ref("");
const rating = ref(0);
const shareLink = ref("");
const shareInput = ref(null);
const dialogError = ref("");
const liked = computed(() => props.feedback?.rating === 1);
const endpoint = computed(() => "/api/conversations/" + props.conversationId
    + "/turns/" + props.turnId + "/answers/" + props.version);

async function saveFeedback(body) {
    const version = props.version;
    const updated = await json(endpoint.value + "/feedback", body, props.username, "PUT");
    emit("feedback", version, updated);
}

async function like() {
    busy.value = true;
    notice.value = "";
    try {
        await saveFeedback({rating: liked.value ? 0 : 1});
    } catch (error) {
        emit("error", error);
    } finally {
        busy.value = false;
    }
}

function openFeedback() {
    note.value = props.feedback?.note || "";
    rating.value = props.feedback?.rating || 0;
    dialogError.value = "";
    feedbackDialog.value.showModal();
}

function showDialogError(error) {
    if (error.status === 401) {
        emit("error", error);
    } else {
        dialogError.value = error.message;
    }
}

async function submitFeedback() {
    if (busy.value) return;
    dialogError.value = "";
    busy.value = true;
    try {
        await saveFeedback({note: note.value, rating: rating.value});
        feedbackDialog.value.close();
        notice.value = "反馈已保存";
    } catch (error) {
        showDialogError(error);
    } finally {
        busy.value = false;
    }
}

async function copyAnswer() {
    notice.value = "";
    try {
        await copyText(props.reply.answer);
        notice.value = "回答已复制";
    } catch (error) {
        emit("error", error);
    }
}

function updateLink(token) {
    const url = new URL(window.location.pathname, window.location.origin);
    if (token) url.searchParams.set("share", token);
    shareLink.value = token ? url.href : "";
}

async function openShare() {
    dialogError.value = "";
    shareLink.value = "";
    shareDialog.value.showModal();
    busy.value = true;
    try {
        const result = await json(endpoint.value + "/share", undefined, props.username);
        updateLink(result.token);
    } catch (error) {
        showDialogError(error);
    } finally {
        busy.value = false;
    }
}

async function updateShare(revoke = false) {
    dialogError.value = "";
    busy.value = true;
    try {
        const result = await json(endpoint.value + "/share", revoke ? undefined : {}, props.username, revoke ? "DELETE" : "POST");
        updateLink(result.token);
        if (revoke) notice.value = "分享已撤销";
    } catch (error) {
        showDialogError(error);
    } finally {
        busy.value = false;
    }
}

async function copyLink() {
    notice.value = "";
    try {
        await copyText(shareLink.value);
        notice.value = "链接已复制";
        shareDialog.value.close();
    } catch (error) {
        showDialogError(error);
        shareInput.value?.select();
    }
}
</script>

<template>
    <div class="answer-actions" aria-label="回答操作">
        <button v-if="reply" type="button" :disabled="disabled || busy" :aria-pressed="liked" @click="like">点赞</button>
        <button v-if="reply" type="button" :disabled="disabled || busy" @click="openFeedback">反馈</button>
        <button type="button" :disabled="disabled || busy" @click="emit('retry')">重新生成</button>
        <button v-if="reply?.answer" type="button" :disabled="disabled || busy" @click="copyAnswer">复制</button>
        <button v-if="reply?.answer && reply.mode !== 'unavailable'" type="button" :disabled="disabled || busy"
            @click="openShare">分享</button>
        <span v-if="notice" class="answer-action-notice" role="status">{{ notice }}</span>
    </div>
    <dialog ref="feedbackDialog" class="answer-dialog" aria-label="回答反馈">
        <form @submit.prevent="submitFeedback">
            <h2>回答反馈</h2>
            <label>
                评价
                <select v-model.number="rating">
                    <option :value="0">仅填写反馈</option>
                    <option :value="1">有帮助</option>
                    <option :value="-1">没帮助</option>
                </select>
            </label>
            <label>反馈说明<textarea v-model="note" rows="4" maxlength="1000" placeholder="这条回答哪里可以改进？"></textarea></label>
            <p v-if="dialogError" class="form-error" role="alert">{{ dialogError }}</p>
            <div class="dialog-actions">
                <button type="button" :disabled="busy" @click="feedbackDialog.close()">取消</button>
                <button class="primary" type="submit" :disabled="busy">保存反馈</button>
            </div>
        </form>
    </dialog>
    <dialog ref="shareDialog" class="answer-dialog" aria-label="分享回答">
        <div class="dialog-body">
            <h2>分享回答</h2>
            <p>持有链接的人可查看这条问题和所选的回答版本。</p>
            <label v-if="shareLink">分享链接<input ref="shareInput" :value="shareLink" readonly @focus="$event.target.select()"></label>
            <p v-if="dialogError" class="form-error" role="alert">{{ dialogError }}</p>
            <div class="dialog-actions">
                <button type="button" :disabled="busy" @click="shareDialog.close()">关闭</button>
                <button v-if="shareLink" type="button" :disabled="busy" @click="updateShare(true)">撤销分享</button>
                <button v-if="shareLink" class="primary" type="button" :disabled="busy" @click="copyLink">复制链接</button>
                <button v-else class="primary" type="button" :disabled="busy" @click="updateShare()">生成链接</button>
            </div>
        </div>
    </dialog>
</template>
