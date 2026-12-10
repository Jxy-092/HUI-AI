<script setup>
import { computed, ref, watch } from "vue";
import AnswerControls from "./AnswerControls.vue";
import AnswerIcon from "./AnswerIcon.vue";
import ChatMessage from "./ChatMessage.vue";

const props = defineProps({
    turn: {type: Object, required: true},
    type: {type: String, required: true},
    conversationId: {type: String, required: true},
    username: {type: String, required: true},
    live: {type: Object, default: null},
    disabled: Boolean
});
const emit = defineEmits(["retry", "feedback", "error"]);
const versions = computed(() => [{version: 1, reply: props.turn.reply, feedback: props.turn.feedback}, ...(props.turn.revisions || [])]);
const latest = computed(() => versions.value.at(-1).version);
const selection = ref(latest.value);
const selected = computed(() => versions.value.find(version => version.version === selection.value) || versions.value.at(-1));
const index = computed(() => versions.value.indexOf(selected.value));

watch(latest, value => { selection.value = value; });

function move(distance) {
    selection.value = versions.value[index.value + distance].version;
}
</script>

<template>
    <div class="answer-block">
        <ChatMessage v-if="live" :type="type" :text="live.text" streaming />
        <template v-else>
            <ChatMessage :type="type" :reply="selected.reply" />
            <AnswerControls :key="selected.version" :conversation-id="conversationId" :turn-id="turn.id"
                :username="username" :version="selected.version" :reply="selected.reply" :feedback="selected.feedback"
                :disabled="disabled" @retry="emit('retry')" @feedback="(version, value) => emit('feedback', version, value)"
                @error="emit('error', $event)">
                <div v-if="versions.length > 1" class="answer-versions" role="group" aria-label="回答版本">
                    <button type="button" aria-label="上一个版本" :disabled="index < 1" @click="move(-1)"><AnswerIcon name="back" /></button>
                    <span>版本 {{ index + 1 }} / {{ versions.length }}</span>
                    <button type="button" aria-label="下一个版本" :disabled="index >= versions.length - 1" @click="move(1)">
                        <AnswerIcon name="next" />
                    </button>
                </div>
            </AnswerControls>
        </template>
    </div>
</template>
