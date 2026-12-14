<script setup>
defineProps({
    account: {type: Object, required: true},
    conversations: {type: Array, required: true},
    currentId: {type: String, default: ""},
    sidebarOpen: Boolean,
    importAvailable: Boolean,
    busy: Boolean
});
const emit = defineEmits(["knowledge", "close", "new-chat", "open", "import", "logout"]);
const labels = {java: "Java 助手", general: "通用助手"};
const dateFormat = new Intl.DateTimeFormat("zh-CN", {month: "numeric", day: "numeric"});
</script>

<template>
    <aside id="sidebar" class="sidebar" aria-label="会话与账号" :data-open="String(sidebarOpen)">
        <div class="brand"><span class="brand-mark" aria-hidden="true">J</span><span>Java 知识助手</span>
            <button class="drawer-close" type="button" aria-label="关闭历史对话" @click="emit('close')">×</button>
        </div>
        <button class="new-chat" type="button" :disabled="busy" @click="emit('new-chat')">
            <span aria-hidden="true">＋</span> 新对话
        </button>
        <button class="new-chat" type="button" :disabled="busy" @click="emit('knowledge')">私有知识库</button>
        <section class="history" aria-labelledby="history-heading">
            <h2 id="history-heading">历史对话</h2>
            <p v-if="!conversations.length">暂无历史对话</p>
            <ol aria-label="已保存的对话">
                <li v-for="item in conversations" :key="item.id">
                    <button type="button" :aria-current="item.id === currentId ? 'true' : undefined" :disabled="busy"
                        @click="emit('open', item.id)">
                        <span class="history-title">{{ item.title }}</span>
                        <span class="history-meta">{{ labels[item.type] }} · {{ dateFormat.format(item.updatedAt) }}</span>
                    </button>
                </li>
            </ol>
        </section>
        <button v-if="importAvailable" class="sidebar-action" type="button" :disabled="busy" @click="emit('import')">
            导入浏览器中的旧对话
        </button>
        <div class="account">
            <span class="avatar" aria-hidden="true">{{ account.username.slice(0, 1).toUpperCase() }}</span>
            <span id="account-name">{{ account.username }}</span>
            <button class="sidebar-action" type="button" :disabled="busy" @click="emit('logout')">退出</button>
        </div>
    </aside>
</template>
