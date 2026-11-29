package net.maruniko.editlocale.pack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.maruniko.editlocale.EditLocale;
import net.maruniko.editlocale.core.TranslationOverlayStore;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class ResourcePackImporter {
    private static final Pattern LANG_ENTRY_PATTERN =
            Pattern.compile("^assets/([^/]+)/lang/([^/]+)\\.json$");

    private ResourcePackImporter() {
    }

    public record ImportResult(String packName, int importedCount, int namespaceCount) {
    }

    public static List<Path> listAvailablePacks() {
        Path packDir = Minecraft.getInstance().getResourcePackDirectory();
        if (!Files.isDirectory(packDir)) {
            return List.of();
        }

        List<Path> packs = new ArrayList<>();
        try (Stream<Path> stream = Files.list(packDir)) {
            stream.filter(ResourcePackImporter::isResourcePackCandidate)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(packs::add);
        } catch (IOException e) {
            EditLocale.LOGGER.error("Failed to scan resourcepacks directory: {}", packDir, e);
        }
        return packs;
    }

    private static boolean isResourcePackCandidate(Path path) {
        if (Files.isDirectory(path)) {
            return Files.exists(path.resolve("pack.mcmeta")) || Files.isDirectory(path.resolve("assets"));
        }
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(path) && name.endsWith(".zip");
    }

    public static ImportResult importPack(Path packPath, boolean overwriteExisting) throws IOException {
        String targetLang = TranslationOverlayStore.INSTANCE.getCurrentLanguage().toLowerCase(Locale.ROOT);
        Map<String, String> collected = new LinkedHashMap<>();
        int matchedNamespaces;

        if (Files.isDirectory(packPath)) {
            matchedNamespaces = readFromDirectory(packPath, targetLang, collected);
        } else {
            matchedNamespaces = readFromZip(packPath, targetLang, collected);
        }

        if (collected.isEmpty()) {
            throw new IllegalStateException("No lang/" + targetLang + ".json entries found in " + packPath.getFileName());
        }

        TranslationOverlayStore.INSTANCE.putAll(collected, overwriteExisting);
        return new ImportResult(packPath.getFileName().toString(), collected.size(), matchedNamespaces);
    }

    private static int readFromZip(Path zipPath, String targetLang, Map<String, String> out) throws IOException {
        int nsCount = 0;
        try (ZipFile zipFile = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String normalized = entry.getName().replace('\\', '/');
                Matcher matcher = LANG_ENTRY_PATTERN.matcher(normalized);
                if (!matcher.matches()) {
                    continue;
                }
                if (!matcher.group(2).equalsIgnoreCase(targetLang)) {
                    continue;
                }

                try (InputStream is = zipFile.getInputStream(entry)) {
                    if (parseLangJson(is, out) > 0) {
                        nsCount++;
                    }
                } catch (Exception e) {
                    EditLocale.LOGGER.warn("Failed to parse '{}' in '{}': {}", normalized, zipPath.getFileName(), e.getMessage());
                }
            }
        }
        return nsCount;
    }

    private static int readFromDirectory(Path dirPath, String targetLang, Map<String, String> out) throws IOException {
        Path assetsDir = dirPath.resolve("assets");
        if (!Files.isDirectory(assetsDir)) {
            return 0;
        }

        int nsCount = 0;
        try (Stream<Path> namespaces = Files.list(assetsDir)) {
            List<Path> nsDirs = namespaces.filter(Files::isDirectory).toList();
            for (Path nsDir : nsDirs) {
                Path langFile = nsDir.resolve("lang").resolve(targetLang + ".json");
                if (!Files.isRegularFile(langFile)) {
                    continue;
                }
                try (InputStream is = Files.newInputStream(langFile)) {
                    if (parseLangJson(is, out) > 0) {
                        nsCount++;
                    }
                } catch (Exception e) {
                    EditLocale.LOGGER.warn("Failed to parse '{}': {}", langFile, e.getMessage());
                }
            }
        }
        return nsCount;
    }

    private static int parseLangJson(InputStream stream, Map<String, String> out) {
        JsonElement parsed = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        if (!parsed.isJsonObject()) {
            return 0;
        }
        JsonObject obj = parsed.getAsJsonObject();
        int count = 0;
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            if (entry.getValue().isJsonPrimitive()) {
                out.put(entry.getKey(), entry.getValue().getAsString());
                count++;
            }
        }
        return count;
    }
}