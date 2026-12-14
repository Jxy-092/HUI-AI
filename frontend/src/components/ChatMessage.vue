<script setup>
import { computed } from "vue";

const props = defineProps({
    type: {type: String, default: "java"},
    question: {type: String, default: ""},
    reply: {type: Object, default: null},
    streaming: Boolean,
    text: {type: String, default: ""}
});
const labels = {java: "Java 助手", general: "通用助手"};
const sources = computed(() => (props.reply?.sources || []).filter(source => source && source.title && (!source.url || /^https:\/\//.test(source.url))));
const title = computed(() => {
    if (props.question) return "你";
    if (props.reply?.mode === "stopped") return "已停止回答";
    if (props.reply?.mode === "knowledge") return "内置知识条目";
    if (props.reply?.mode === "unavailable") return "模型回答未完成";
    return props.reply && props.type === "java" && !sources.value.length ? "模型回答" : labels[props.type];
});
const parts = computed(() => (props.reply?.answer || "").split("```"));
</script>

<template>
    <article class="message" :class="question ? 'user' : 'assistant'">
        <div class="message-label">{{ title }}</div>
        <p v-if="question">{{ question }}</p>
        <p v-else-if="streaming" class="stream-text">{{ text }}</p>
        <template v-else-if="reply">
            <template v-for="(part, index) in parts" :key="index">
                <pre v-if="index % 2"><code>{{ part.replace(/^[\w+-]*\r?\n/, "").trimEnd() }}</code></pre>
                <p v-else-if="part.trim()">{{ part.trim() }}</p>
            </template>
            <div v-if="sources.length" class="references">
                参考资料
                <template v-for="(source, index) in sources" :key="index">
                    <a v-if="source.url" :href="source.url" target="_blank" rel="noopener noreferrer">{{ source.title }}</a>
                    <span v-else>{{ source.title }}</span>
                </template>
            </div>
            <p v-if="reply.modelError" class="model-error">{{ reply.modelError }}</p>
        </template>
        <p v-else>这条问题暂无已保存的回答。</p>
    </article>
</template>
