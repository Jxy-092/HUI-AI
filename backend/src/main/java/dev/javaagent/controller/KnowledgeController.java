package dev.javaagent.controller;

import dev.javaagent.common.ApiException;
import dev.javaagent.config.ApiInterceptor;
import dev.javaagent.model.KnowledgeItem;
import dev.javaagent.model.UserAccount;
import dev.javaagent.service.DocumentReader;
import dev.javaagent.service.KnowledgeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {
    @Autowired
    private KnowledgeService service;
    @Autowired
    private DocumentReader reader;

    @GetMapping
    public List<KnowledgeItem> list(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user) {
        return service.bases(user.id);
    }

    @PostMapping
    public KnowledgeItem create(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user, @RequestBody KnowledgeItem data) {
        return service.saveBase(user.id, null, data);
    }

    @PutMapping("/{base}")
    public KnowledgeItem edit(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                              @PathVariable("base") String base, @RequestBody KnowledgeItem data) {
        return service.saveBase(user.id, base, data);
    }

    @GetMapping("/{base}")
    public Map<String, Object> details(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user, @PathVariable("base") String base) {
        return service.details(user.id, base);
    }

    @DeleteMapping({"/{base}", "/{base}/documents/{doc}"})
    public Map<String, Boolean> delete(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                       @PathVariable("base") String base, @PathVariable(value = "doc", required = false) String doc) {
        service.delete(user.id, base, doc);
        return Collections.singletonMap("deleted", true);
    }

    @PostMapping("/{base}/categories")
    public Map<String, Boolean> category(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                        @PathVariable("base") String base, @RequestBody KnowledgeItem data) {
        service.saveCategory(user.id, base, data);
        return Collections.singletonMap("saved", true);
    }

    @DeleteMapping("/{base}/categories/{id}")
    public Map<String, Boolean> removeCategory(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                              @PathVariable("base") String base, @PathVariable("id") String id) {
        service.deleteCategory(user.id, base, id);
        return Collections.singletonMap("deleted", true);
    }

    @PostMapping("/{base}/qa")
    public KnowledgeItem qa(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                            @PathVariable("base") String base, @RequestBody KnowledgeItem data) {
        return service.add(user.id, base, data.title, "qa", data.categoryId, data.content);
    }

    @PostMapping("/{base}/upload")
    public KnowledgeItem upload(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user, @PathVariable("base") String base,
                                @RequestParam("file") MultipartFile file, @RequestParam(value = "categoryId", required = false) String categoryId) {
        service.owned(user.id, base, false);
        String name = Objects.toString(file.getOriginalFilename(), "").replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        String kind = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return service.add(user.id, base, name, kind, categoryId, reader.read(file, kind));
    }

    @GetMapping("/{base}/documents/{doc}")
    public List<KnowledgeItem> preview(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                       @PathVariable("base") String base, @PathVariable("doc") String doc) {
        return service.preview(user.id, base, doc);
    }

    @PutMapping("/{base}/documents/{doc}")
    public Map<String, Boolean> update(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                       @PathVariable("base") String base, @PathVariable("doc") String doc, @RequestBody KnowledgeItem data) {
        service.update(user.id, base, doc, data);
        return Collections.singletonMap("saved", true);
    }

    @PostMapping("/{base}/documents/{doc}/index")
    public Map<String, Boolean> index(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                      @PathVariable("base") String base, @PathVariable("doc") String doc) {
        service.index(user.id, base, doc);
        return Collections.singletonMap("indexed", true);
    }

    @PostMapping("/{base}/search")
    public KnowledgeService.Results search(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user,
                                          @PathVariable("base") String base, @RequestBody KnowledgeItem data) {
        return service.search(user.id, base, data.categoryId, data.content);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(org.springframework.http.HttpStatus.CONFLICT)
    public Map<String, String> duplicate() {
        return Collections.singletonMap("error", "名称已存在，请更换名称。");
    }
}
