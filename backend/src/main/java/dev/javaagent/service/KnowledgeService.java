package dev.javaagent.service;

import com.google.gson.JsonArray;
import dev.javaagent.common.ApiException;
import dev.javaagent.mapper.KnowledgeMapper;
import dev.javaagent.model.KnowledgeItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class KnowledgeService {
    private static final Pattern TERM = Pattern.compile("(?=(\\p{IsHan}{2}))|[a-z0-9_]+");
    @Autowired
    private KnowledgeMapper mapper;
    @Autowired
    private VectorStore vectors;
    @Autowired
    private TransactionTemplate transactions;

    public List<KnowledgeItem> bases(long user) {
        return mapper.bases(user);
    }

    public KnowledgeItem owned(long user, String base, boolean lock) {
        KnowledgeItem item = mapper.owned(user, base, lock);
        if (item == null) throw new ApiException(404, "知识库不存在。");
        return item;
    }

    public Map<String, Object> details(long user, String base) {
        owned(user, base, false);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("categories", mapper.categories(base));
        data.put("documents", mapper.documents(base));
        data.put("model", vectors.model());
        return data;
    }

    private KnowledgeItem document(String base, String id) {
        KnowledgeItem item = mapper.document(base, id);
        if (item == null) throw new ApiException(404, "资料不存在。");
        return item;
    }

    private void checkCategory(String base, String id) {
        if (id != null && mapper.categories(base).stream().noneMatch(item -> id.equals(item.id))) {
            throw new ApiException(400, "分类不属于该知识库。");
        }
    }

    private String required(String value, int max) {
        if (value == null || value.trim().isEmpty() || value.length() > max) {
            throw new ApiException(400, "请填写必填内容，长度不能超过 " + max + " 个字符。");
        }
        return value.trim();
    }

    @Transactional
    public KnowledgeItem saveBase(long user, String base, KnowledgeItem item) {
        item.name = required(item.name, 80);
        item.description = item.description == null ? "" : item.description.trim();
        if (item.description.length() > 500) throw new ApiException(400, "知识库说明最多 500 个字符。");
        if (base == null) {
            item.id = UUID.randomUUID().toString();
            mapper.addBase(user, item);
        } else {
            owned(user, base, true);
            item.id = base;
            mapper.editBase(item);
        }
        return item;
    }

    @Transactional
    public void saveCategory(long user, String base, KnowledgeItem item) {
        owned(user, base, true);
        item.baseId = base;
        item.name = required(item.name, 80);
        if (item.id == null) {
            item.id = UUID.randomUUID().toString();
            mapper.addCategory(item);
        } else {
            checkCategory(base, item.id);
            mapper.editCategory(item);
        }
    }

    @Transactional
    public void deleteCategory(long user, String base, String id) {
        owned(user, base, true);
        mapper.deleteCategory(base, id);
    }

    @Transactional
    public void delete(long user, String base, String id) {
        owned(user, base, true);
        if (id == null) {
            for (KnowledgeItem item : mapper.documents(base)) vectors.remove(item.embeddingModel, item.id);
            mapper.deleteBase(base);
        } else {
            KnowledgeItem item = document(base, id);
            vectors.remove(item.embeddingModel, id);
            mapper.deleteDocument(id);
        }
    }

    @Transactional
    public void update(long user, String base, String id, KnowledgeItem changes) {
        owned(user, base, true);
        KnowledgeItem item = document(base, id);
        checkCategory(base, changes.categoryId);
        item.categoryId = changes.categoryId;
        item.enabled = changes.enabled;
        mapper.editDocument(item);
    }

    @Transactional
    public KnowledgeItem add(long user, String base, String title, String kind, String category, String text) {
        owned(user, base, true);
        checkCategory(base, category);
        KnowledgeItem item = new KnowledgeItem();
        item.id = UUID.randomUUID().toString();
        item.baseId = base;
        item.title = required(title, 255);
        item.categoryId = category;
        item.kind = kind;
        item.createdAt = System.currentTimeMillis();
        mapper.addDocument(item);
        boolean qa = "qa".equals(kind);
        String content = required(text, qa ? 4000 : 200000);
        List<KnowledgeItem> chunks = new ArrayList<>();
        int length = content.codePointCount(0, content.length());
        for (int start = 0; start < length; start += 720) {
            int end = qa ? length : Math.min(start + 800, length);
            KnowledgeItem chunk = new KnowledgeItem();
            chunk.id = UUID.randomUUID().toString();
            chunk.documentId = item.id;
            chunk.positionNo = chunks.size() + 1;
            chunk.content = content.substring(content.offsetByCodePoints(0, start), content.offsetByCodePoints(0, end));
            chunks.add(chunk);
            if (end == length) break;
        }
        mapper.addChunks(chunks);
        item.chunks = chunks.size();
        return item;
    }

    public List<KnowledgeItem> preview(long user, String base, String doc) {
        owned(user, base, false);
        document(base, doc);
        return mapper.chunks(user, base, doc, null, false, null);
    }

    public void index(long user, String base, String doc) {
        List<KnowledgeItem> chunks = preview(user, base, doc);
        if (chunks.isEmpty()) throw new ApiException(404, "资料不存在。");
        JsonArray points = vectors.prepare(chunks);
        transactions.executeWithoutResult(status -> {
            owned(user, base, true);
            KnowledgeItem current = document(base, doc);
            vectors.publish(points);
            if (!vectors.model().equals(current.embeddingModel)) vectors.remove(current.embeddingModel, doc);
            current.embeddingModel = vectors.model();
            mapper.editDocument(current);
        });
    }

    public static class Results {
        public List<KnowledgeItem> hits = new ArrayList<>();
        public String warning;
    }

    public Results search(long user, String base, String category, String question) {
        if (base != null) {
            owned(user, base, false);
            checkCategory(base, category);
        }
        String query = required(question, 2000);
        Set<String> terms = new LinkedHashSet<>();
        Matcher matcher = TERM.matcher(query.toLowerCase(Locale.ROOT));
        while (terms.size() < 16 && matcher.find()) {
            terms.add(matcher.group(1) == null ? matcher.group() : matcher.group(1));
        }
        if (terms.isEmpty()) terms.add(query.toLowerCase(Locale.ROOT));
        Results result = new Results();
        List<String> docs = mapper.indexedDocs(user, base, category, vectors.model());
        if (!docs.isEmpty()) {
            try {
                Map<String, Double> scores = vectors.search(query, docs);
                if (!scores.isEmpty()) {
                    // Authorize every match again after the network call, including its current enabled state.
                    for (KnowledgeItem hit : mapper.chunks(user, base, null, category, true, new ArrayList<>(scores.keySet()))) {
                        if (!docs.contains(hit.documentId)) continue;
                        hit.score = scores.get(hit.id);
                        hit.matchType = "向量";
                        result.hits.add(hit);
                    }
                }
            } catch (ApiException unavailable) {
                result.warning = unavailable.getMessage() + " 已使用关键词检索。";
            }
        }
        List<KnowledgeItem> keywords = mapper.keywords(user, base, category, query, new ArrayList<>(terms));
        for (KnowledgeItem item : keywords) {
            item.matchType = item.score > 1 ? "标准问答" : "关键词";
            item.score = Math.min(1, item.score);
        }
        Set<String> seen = new HashSet<>();
        result.hits.addAll(keywords);
        result.hits.sort(Comparator.comparingDouble((KnowledgeItem item) ->
            "标准问答".equals(item.matchType) ? 2 : item.score).reversed());
        result.hits.removeIf(hit -> !seen.add(hit.id));
        if (result.hits.size() > 5) result.hits = result.hits.subList(0, 5);
        return result;
    }
}
