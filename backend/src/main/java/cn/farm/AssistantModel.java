package cn.farm;

import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class AssistantModel {
    private final Path keyFile;
    private final String model;
    private volatile StreamingChatModel client;
    private volatile String apiKey = "";

    AssistantModel(@Value("${farm.assistant.api-key:}") String key,
                   @Value("${farm.assistant.model:deepseek-flash}") String model,
                   @Value("${farm.assistant.key-file:.local/deepseek-api-key}") String keyFile) {
        this.keyFile = Path.of(keyFile).toAbsolutePath().normalize();
        this.model = model;
        try {
            String configured = Files.exists(this.keyFile) ? Files.readString(this.keyFile).strip() : key.strip();
            client = configured.isEmpty() ? null : createClient(configured);
            apiKey = configured;
        } catch (IOException e) {
            throw new IllegalStateException("无法读取经营助手服务端配置", e);
        }
    }

    private StreamingChatModel createClient(String key) {
        return OpenAiStreamingChatModel.builder()
                .httpClientBuilder(new dev.langchain4j.http.client.jdk.JdkHttpClientBuilder().httpClientBuilder(AssistantHttpClients.builder()))
                .baseUrl("https://api.deepseek.com/v1")
                .apiKey(key)
                .modelName(model)
                .timeout(Duration.ofSeconds(45))
                .maxTokens(2500)
                .accumulateToolCallId(false)
                .customParameters(Map.of("thinking", Map.of("type", "disabled")))
                .logRequests(false)
                .logResponses(false)
                .build();
    }

    StreamingChatModel client() { return client; }
    String key() { return apiKey; }
    String modelName() { return model; }

    synchronized void saveKey(String input) {
        String key = input == null ? "" : input.strip();
        if (key.length() > 512 || !key.matches("[!-~]+"))
            throw new Domain.Problem(400, "请输入有效的 DeepSeek API Key");
        StreamingChatModel updated = createClient(key);
        Path temporary = null;
        try {
            Path directory = Files.createDirectories(keyFile.getParent());
            if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                temporary = Files.createTempFile(directory, "assistant-key-", ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            } else {
                temporary = Files.createTempFile(directory, "assistant-key-", ".tmp");
                var attributes = Files.getFileAttributeView(temporary, AclFileAttributeView.class);
                if (attributes == null) throw new IOException("File permissions unavailable");
                attributes.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                        .setPrincipal(attributes.getOwner()).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
            }
            Files.writeString(temporary, key);
            Files.move(temporary, keyFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            client = updated;
            apiKey = key;
        } catch (IOException e) {
            throw new Domain.Problem(500, "无法保存服务端配置，请检查文件权限");
        } finally {
            if (temporary != null) try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
        }
    }
}
