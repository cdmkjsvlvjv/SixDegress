package com.sixdegrees.service.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class ImageStorageService {

    private static final Map<String, String> CONTENT_TYPE_EXTENSIONS = new HashMap<String, String>();

    static {
        CONTENT_TYPE_EXTENSIONS.put("image/jpeg", "jpg");
        CONTENT_TYPE_EXTENSIONS.put("image/jpg", "jpg");
        CONTENT_TYPE_EXTENSIONS.put("image/png", "png");
        CONTENT_TYPE_EXTENSIONS.put("image/gif", "gif");
        CONTENT_TYPE_EXTENSIONS.put("image/webp", "webp");
    }

    private final Path uploadRoot;

    public ImageStorageService(@Value("${app.upload.dir:uploads}") String uploadDir) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    public String storeAvatar(byte[] content, String contentType) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("图片文件不能为空");
        }
        String normalizedContentType = contentType == null
                ? ""
                : contentType.trim().toLowerCase(Locale.ROOT);
        String extension = CONTENT_TYPE_EXTENSIONS.get(normalizedContentType);
        if (extension == null) {
            throw new IllegalArgumentException("仅支持 JPEG、PNG、GIF、WEBP 格式的图片");
        }
        if (!matchesSignature(extension, content)) {
            throw new IllegalArgumentException("图片文件内容与格式不匹配");
        }

        String fileName = UUID.randomUUID().toString().replace("-", "") + "." + extension;
        try {
            Path avatarDirectory = uploadRoot.resolve("avatars");
            Files.createDirectories(avatarDirectory);
            Files.write(
                    avatarDirectory.resolve(fileName),
                    content,
                    StandardOpenOption.CREATE_NEW
            );
        } catch (IOException exception) {
            throw new IllegalStateException("保存图片失败", exception);
        }
        return "/uploads/avatars/" + fileName;
    }

    private boolean matchesSignature(String extension, byte[] content) {
        if ("jpg".equals(extension)) {
            return content.length >= 3
                    && (content[0] & 0xFF) == 0xFF
                    && (content[1] & 0xFF) == 0xD8
                    && (content[2] & 0xFF) == 0xFF;
        }
        if ("png".equals(extension)) {
            return startsWith(content, new byte[]{
                    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
            });
        }
        if ("gif".equals(extension)) {
            return startsWith(content, "GIF87a".getBytes(StandardCharsets.US_ASCII))
                    || startsWith(content, "GIF89a".getBytes(StandardCharsets.US_ASCII));
        }
        if ("webp".equals(extension)) {
            return content.length >= 12
                    && startsWith(content, "RIFF".getBytes(StandardCharsets.US_ASCII))
                    && content[8] == 'W' && content[9] == 'E'
                    && content[10] == 'B' && content[11] == 'P';
        }
        return false;
    }

    private boolean startsWith(byte[] content, byte[] prefix) {
        if (content.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
