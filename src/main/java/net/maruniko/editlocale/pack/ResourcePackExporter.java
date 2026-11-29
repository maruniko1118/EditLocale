package net.maruniko.editlocale.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.maruniko.editlocale.core.LanguageSnapshotManager;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ResourcePackExporter {
    private static final int PACK_FORMAT_1_21_1 = 34;
    private static final Pattern VALID_NAMESPACE = Pattern.compile("^[a-z0-9_.-]+$");
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private ResourcePackExporter() {
    }

    public record ExportResult(Path outputPath, int entryCount, int namespaceCount) {
    }

    public static ExportResult exportCurrentLanguage() throws IOException {
        String langCode = TranslationOverlayStore.INSTANCE.getCurrentLanguage();
        Map<String, String> overrides = TranslationOverlayStore.INSTANCE.getAll();
        if (overrides.isEmpty()) {
            throw new IllegalStateException("No edited translations to export for '" + langCode + "'.");
        }

        Map<String, Map<String, String>> groupedByNamespace = new TreeMap<>();
        for (Map.Entry<String, String> entry : overrides.entrySet()) {
            String key = entry.getKey();
            String namespace = resolveNamespace(key);
            groupedByNamespace
                    .computeIfAbsent(namespace, ignored -> new TreeMap<>())
                    .put(key, entry.getValue());
        }

        Path packDir = Minecraft.getInstance().getResourcePackDirectory();
        Files.createDirectories(packDir);
        Path outputZip = packDir.resolve("EditLocale_" + langCode + ".zip");

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outputZip), StandardCharsets.UTF_8)) {
            writeUtf8Entry(zos, "pack.mcmeta", buildPackMcmeta(langCode));

            for (Map.Entry<String, Map<String, String>> nsEntry : groupedByNamespace.entrySet()) {
                String entryPath = "assets/" + nsEntry.getKey() + "/lang/" + langCode + ".json";
                String json = GSON.toJson(nsEntry.getValue()) + "\n";
                writeUtf8Entry(zos, entryPath, json);
            }
        }

        return new ExportResult(outputZip, overrides.size(), groupedByNamespace.size());
    }

    private static String resolveNamespace(String translationKey) {
        String known = LanguageSnapshotManager.INSTANCE.getNamespaceForKey(translationKey);
        if (known != null && VALID_NAMESPACE.matcher(known).matches()) {
            return known;
        }

        String[] parts = translationKey.split("\\.");
        if (parts.length >= 3 && VALID_NAMESPACE.matcher(parts[1]).matches()) {
            return parts[1];
        }
        return "minecraft";
    }

    private static String buildPackMcmeta(String langCode) {
        JsonObject pack = new JsonObject();
        pack.addProperty("pack_format", PACK_FORMAT_1_21_1);
        pack.addProperty("description", "EditLocale translation pack (" + langCode + ")");

        JsonObject root = new JsonObject();
        root.add("pack", pack);
        return GSON.toJson(root) + "\n";
    }

    private static void writeUtf8Entry(ZipOutputStream zos, String path, String content) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        zos.putNextEntry(entry);
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}