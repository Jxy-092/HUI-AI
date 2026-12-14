<script setup>
import { computed, onMounted, ref } from "vue";
import { json } from "../api.js";
import "./knowledge.css";

const props = defineProps({username: String, initialId: String});
const emit = defineEmits(["back", "bases", "choose", "expired"]);
const bases = ref([]);
const selected = ref("");
const base = computed(() => bases.value.find(item => item.id === selected.value));
const detail = ref({categories: [], documents: []});
const category = ref("");
const visible = computed(() => detail.value.documents.filter(item => !category.value || item.categoryId === category.value));
const dialog = ref(null);
const editor = ref("");
const form = ref({});
const busy = ref("");
const error = ref("");
const notice = ref("");
const query = ref("");
const results = ref(null);
const preview = ref([]);
const file = ref(null);
const path = computed(() => "/api/knowledge/" + selected.value);
const titles = {base: "知识库信息", category: "分类管理", qa: "录入标准问答", upload: "上传文档", preview: "资料分段"};

function api(url, body, method) {
    return json(url, body, props.username, method);
}

async function run(label, action) {
    if (busy.value) return;
    busy.value = label;
    notice.value = error.value = "";
    try {
        await action();
    } catch (failure) {
        if (failure.status === 401) emit("expired", failure);
        else error.value = failure.message || "操作失败，请重试。";
    } finally {
        busy.value = "";
    }
}

async function load(id) {
    const data = id ? await api("/api/knowledge/" + id) : {categories: [], documents: []};
    if (selected.value !== id || !data.categories.some(item => item.id === category.value)) category.value = "";
    selected.value = id;
    detail.value = data;
    results.value = null;
}

async function refresh(id) {
    bases.value = await api("/api/knowledge");
    emit("bases", bases.value);
    await load(bases.value.some(item => item.id === id) ? id : bases.value[0]?.id || "");
}

onMounted(() => run("正在加载", () => refresh(props.initialId)));

function edit(type, item = {}) {
    editor.value = type;
    form.value = {enabled: true, categoryId: category.value || null, ...item};
    file.value = null;
    error.value = notice.value = "";
    const input = dialog.value.querySelector('input[type="file"]');
    if (input) input.value = "";
    dialog.value.showModal();
}

function save() {
    run("正在保存", async () => {
        const data = form.value;
        const type = editor.value;
        let id = selected.value;
        if (type === "base") {
            const saved = await api(data.id ? path.value : "/api/knowledge", data, data.id ? "PUT" : "POST");
            id = saved.id;
        } else if (type === "upload") {
            if (!file.value || file.value.size > 10 * 1024 * 1024) throw new Error("请选择 10 MB 以内的文件。");
            const body = new FormData();
            body.append("file", file.value);
            if (data.categoryId) body.append("categoryId", data.categoryId);
            await api(path.value + "/upload", body);
        } else {
            await api(path.value + (type === "qa" ? "/qa" : "/categories"), data);
        }
        dialog.value.close();
        if (type === "base") await refresh(id);
        else await load(id);
        if (type === "qa" || type === "upload") category.value = data.categoryId || "";
        notice.value = "已保存";
    });
}

function remove(suffix, message) {
    if (!window.confirm(message)) return;
    run("正在删除", async () => {
        await api(path.value + suffix, undefined, "DELETE");
        if (suffix) await load(selected.value);
        else await refresh("");
    });
}

function update(item, changes) {
    run("正在更新", async () => {
        await api(path.value + "/documents/" + item.id, {enabled: item.enabled, categoryId: item.categoryId, ...changes}, "PUT");
        await load(selected.value);
    });
}

function index(item) {
    run("正在向量化，请等待完成", async () => {
        await api(path.value + "/documents/" + item.id + "/index", {});
        await load(selected.value);
        notice.value = "向量化完成";
    });
}

function inspect(item) {
    run("正在读取", async () => {
        preview.value = await api(path.value + "/documents/" + item.id);
        edit("preview", item);
    });
}

function search() {
    run("正在检索", async () => {
        results.value = null;
        results.value = await api(path.value + "/search", {content: query.value, categoryId: category.value || null});
    });
}
</script>

<template>
    <main class="kb">
        <header class="kb-row">
            <button @click="emit('back')" :disabled="!!busy">← 返回对话</button>
            <h1>私有知识库</h1>
            <button class="primary" @click="edit('base')" :disabled="!!busy">＋ 新建知识库</button>
        </header>
        <p v-if="error" role="alert" class="form-error">{{ error }}</p>
        <p v-if="busy || notice" role="status">{{ busy || notice }}</p>
        <fieldset :disabled="!!busy" class="kb-grid">
            <nav aria-label="我的知识库">
                <button v-for="item in bases" :key="item.id" :aria-current="item.id === selected"
                    @click="run('正在加载', () => load(item.id))">
                    {{ item.name }} <small v-if="!item.enabled">已停用</small>
                </button>
            </nav>
            <section v-if="base">
                <div class="kb-row">
                    <h2>{{ base.name }}</h2>
                    <button @click="edit('base', base)">编辑</button>
                    <button class="danger" @click="remove('', '确认删除该知识库及所有资料和向量？')">删除库</button>
                    <button class="primary" :disabled="!base.enabled" @click="emit('choose', selected)">用于对话</button>
                </div>
                <p v-if="base.description">{{ base.description }}</p>
                <p v-if="!base.enabled">当前知识库已停用，可在编辑中启用。</p>
                <p>选择知识库后，回答时会把命中片段发给当前模型。使用云端模型时，片段会传给该服务商。</p>
                <div class="kb-row kb-categories">
                    <select v-model="category" aria-label="按分类筛选" @change="results = null">
                        <option value="">全部分类</option>
                        <option v-for="c in detail.categories" :key="c.id" :value="c.id">{{ c.name }}</option>
                    </select>
                    <button @click="edit('category')">新增分类</button>
                    <template v-if="category">
                        <button @click="edit('category', detail.categories.find(c => c.id === category))">改名</button>
                        <button @click="remove('/categories/' + category, '删除分类后，所属资料将转入未分类。继续？')">删除分类</button>
                    </template>
                </div>
                <form class="kb-row" @submit.prevent="search">
                    <input v-model.trim="query" required maxlength="2000" aria-label="测试问题" placeholder="输入问题，测试当前分类的命中结果" @input="results = null">
                    <button class="primary" :disabled="!base.enabled || !query">检索测试</button>
                </form>
                <section v-if="results" class="kb-results" aria-live="polite">
                    <p v-if="results.warning">{{ results.warning }}</p>
                    <p v-if="!results.hits.length">没有匹配的已启用资料</p>
                    <article v-for="hit in results.hits" :key="hit.id">
                        <strong>{{ hit.title }} · #{{ hit.positionNo }}</strong>
                        <small>{{ hit.matchType }} · {{ hit.score.toFixed(3) }}</small>
                        <p>{{ hit.content }}</p>
                    </article>
                </section>
                <div class="kb-row kb-docs">
                    <h2>资料 · {{ visible.length }}</h2>
                    <button @click="edit('qa')">录入标准问答</button>
                    <button class="primary" @click="edit('upload')">上传文档</button>
                </div>
                <p>保存后可按关键词检索。点击「向量化」使用 {{ detail.model }} 建立语义索引。</p>
                <article v-for="item in visible" :key="item.id">
                    <button class="kb-title" @click="inspect(item)">{{ item.title }}</button>
                    <small>{{ item.kind === 'qa' ? '标准问答' : item.kind.toUpperCase() }} · {{ item.chunks }} 段 ·
                        {{ item.embeddingModel === detail.model ? '已向量化' : '待向量化' }} · {{ item.enabled ? '已启用' : '已停用' }}</small>
                    <div class="kb-row">
                        <select :value="item.categoryId || ''" aria-label="资料分类" @change="update(item, {categoryId: $event.target.value || null})">
                            <option value="">未分类</option>
                            <option v-for="c in detail.categories" :key="c.id" :value="c.id">{{ c.name }}</option>
                        </select>
                        <button @click="index(item)">{{ item.embeddingModel === detail.model ? '重新向量化' : '向量化' }}</button>
                        <button @click="update(item, {enabled: !item.enabled})">{{ item.enabled ? '停用' : '启用' }}</button>
                        <button class="danger" @click="remove('/documents/' + item.id, '确认删除这条资料及其向量？')">删除</button>
                    </div>
                </article>
            </section>
            <section v-else-if="!busy"><h2>创建第一个知识库</h2><p>新建后可以上传文档或录入标准问答。</p></section>
        </fieldset>
        <dialog ref="dialog" class="answer-dialog" :aria-label="titles[editor]" @cancel="busy && $event.preventDefault()">
            <form @submit.prevent="save" :key="editor">
                <h2>{{ titles[editor] }}</h2>
                <template v-if="editor === 'preview'">
                    <strong>{{ form.title }}</strong>
                    <article v-for="part in preview" :key="part.id"><small>#{{ part.positionNo }}</small><p>{{ part.content }}</p></article>
                </template>
                <template v-else-if="editor === 'base' || editor === 'category'">
                    <label>名称<input v-model.trim="form.name" maxlength="80" required></label>
                    <template v-if="editor === 'base'">
                        <label>说明<textarea v-model="form.description" maxlength="500" rows="3"></textarea></label>
                        <label class="kb-row"><input type="checkbox" v-model="form.enabled">启用知识库</label>
                    </template>
                </template>
                <template v-else>
                    <label>分类<select v-model="form.categoryId">
                        <option :value="null">未分类</option>
                        <option v-for="c in detail.categories" :key="c.id" :value="c.id">{{ c.name }}</option>
                    </select></label>
                    <template v-if="editor === 'qa'">
                        <label>问题<input v-model.trim="form.title" maxlength="255" required></label>
                        <label>标准答案<textarea v-model.trim="form.content" rows="6" required maxlength="4000"></textarea></label>
                    </template>
                    <label v-else>PDF、Word、Excel、TXT、Markdown · 10 MB 以内
                        <input type="file" required accept=".pdf,.doc,.docx,.xls,.xlsx,.txt,.md,.markdown" @change="file = $event.target.files[0]">
                    </label>
                </template>
                <p v-if="error" role="alert" class="form-error">{{ error }}</p>
                <div class="dialog-actions">
                    <button type="button" :disabled="!!busy" @click="dialog.close(); error = ''">关闭</button>
                    <button v-if="editor !== 'preview'" class="primary" :disabled="!!busy">{{ busy || '保存' }}</button>
                </div>
            </form>
        </dialog>
    </main>
</template>
