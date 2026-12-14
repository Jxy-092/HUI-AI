package dev.javaagent.service;

import dev.javaagent.common.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipInputStream;

@Component
public class DocumentReader {
    private static final int TEXT_LIMIT = 200000;

    public String read(MultipartFile file, String kind) {
        if (file.isEmpty()) throw new ApiException(400, "请选择非空文件。");
        if (file.getSize() > 10 * 1024 * 1024) throw new ApiException(413, "文件大小上限为 10 MB。");
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length > 1 && bytes[0] == 'P' && bytes[1] == 'K') checkArchive(bytes);
            String text = extract(bytes, kind).replace("\u0000", "").replace("\uFEFF", "")
                .replace("\r\n", "\n").trim();
            if (text.isEmpty()) throw new ApiException(400, "未提取到文字，扫描件请先进行 OCR。");
            checkLength(text.length());
            return text;
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ApiException(400, "解析失败，请检查文件格式、加密状态或文本的 UTF-8 编码。");
        }
    }

    private String extract(byte[] bytes, String kind) throws IOException {
        InputStream input = new ByteArrayInputStream(bytes);
        switch (kind) {
            case "txt":
            case "md":
            case "markdown":
                return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            case "pdf":
                try (PDDocument pdf = Loader.loadPDF(bytes)) {
                    if (pdf.getNumberOfPages() > 500) throw new ApiException(413, "PDF 最多支持 500 页。");
                    PDFTextStripper stripper = new PDFTextStripper();
                    return stripper.getText(pdf);
                }
            case "doc":
                try (HWPFDocument doc = new HWPFDocument(input)) {
                    return doc.getRange().text();
                }
            case "docx":
                try (XWPFDocument doc = new XWPFDocument(input);
                     XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
                    return extractor.getText();
                }
            case "xls":
            case "xlsx":
                try (Workbook book = WorkbookFactory.create(input)) {
                    DataFormatter format = new DataFormatter(Locale.CHINA);
                    format.setUseCachedValuesForFormulaCells(true);
                    StringBuilder text = new StringBuilder();
                    for (Sheet sheet : book) {
                        for (Row row : sheet) {
                            for (Cell cell : row) {
                                String value = format.formatCellValue(cell).trim();
                                if (!value.isEmpty()) text.append(value).append('\t');
                                checkLength(text.length());
                            }
                            text.append('\n');
                            checkLength(text.length());
                        }
                    }
                    return text.toString();
                }
            default:
                throw new ApiException(400, "支持 PDF、Word、Excel、TXT 和 Markdown 文件。");
        }
    }

    private void checkLength(int length) {
        if (length > TEXT_LIMIT) throw new ApiException(413, "提取的文本不能超过 20 万字符，请拆分上传。");
    }

    private void checkArchive(byte[] bytes) throws IOException {
        byte[] buffer = new byte[8192];
        int total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            while (zip.getNextEntry() != null) {
                int n;
                while ((n = zip.read(buffer)) != -1) {
                    total += n;
                    if (total > 40 * 1024 * 1024) throw new ApiException(413, "解压后的文件过大，请拆分上传。");
                }
            }
        }
    }
}
