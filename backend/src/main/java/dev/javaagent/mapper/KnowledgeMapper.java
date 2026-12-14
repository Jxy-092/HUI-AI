package dev.javaagent.mapper;

import dev.javaagent.model.KnowledgeItem;
import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface KnowledgeMapper {
    List<KnowledgeItem> bases(@Param("user") long user);
    KnowledgeItem owned(@Param("user") long user, @Param("base") String base, @Param("lock") boolean lock);
    void addBase(@Param("user") long user, @Param("item") KnowledgeItem item);
    void editBase(KnowledgeItem item);
    void deleteBase(String base);
    List<KnowledgeItem> categories(String base);
    void addCategory(KnowledgeItem item);
    void editCategory(KnowledgeItem item);
    void deleteCategory(@Param("base") String base, @Param("id") String id);
    List<KnowledgeItem> documents(String base);
    KnowledgeItem document(@Param("base") String base, @Param("id") String id);
    void addDocument(KnowledgeItem item);
    void editDocument(KnowledgeItem item);
    void deleteDocument(String id);
    void addChunks(@Param("chunks") List<KnowledgeItem> chunks);
    List<KnowledgeItem> chunks(@Param("user") long user, @Param("base") String base,
                               @Param("doc") String doc, @Param("category") String category,
                               @Param("active") boolean active, @Param("ids") List<String> ids);
    List<KnowledgeItem> keywords(@Param("user") long user, @Param("base") String base,
                                 @Param("category") String category, @Param("query") String query,
                                 @Param("terms") List<String> terms);
    List<String> indexedDocs(@Param("user") long user, @Param("base") String base,
                             @Param("category") String category, @Param("model") String model);
}
