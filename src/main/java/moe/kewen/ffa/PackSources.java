package moe.kewen.ffa;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** 仅索引顶级 tacz/ 下的包，不解压、不扫描备份，不从磁盘构造可发放列表。
 * 使用 TaCZ 实际加载的资源 ID 查来源；同名资源出现冲突时要求每个来源都获准。
 */
final class PackSources {
    private static final Pattern ENTRY = Pattern.compile("data/([a-z0-9_.-]+)/index/(guns|attachments)/([a-z0-9_./-]+)\\.json");
    private final Map<String,Set<String>> owners = new HashMap<>();
    private final Map<String,String> names = new TreeMap<>();

    static PackSources scan(Path root, Consumer<String> warning) {
        PackSources result = new PackSources();
        if (!Files.isDirectory(root)) return result;
        try (var paths=Files.list(root)) {
            for (Path p : paths.sorted().toList()) {
                if (Files.isSymbolicLink(p)) continue;
                String file=p.getFileName().toString();
                try {
                    if (Files.isDirectory(p)) {
                        if (!Files.isRegularFile(p.resolve("gunpack.meta.json")) || !Files.isDirectory(p.resolve("data"))) continue;
                        String key;
                        try (var in=Files.newInputStream(p.resolve("gunpack.meta.json"))) { key=main(in); }
                        result.names.put(key,file);
                        try (var files=Files.walk(p.resolve("data"),20)) {
                            files.filter(Files::isRegularFile).forEach(f->result.entry(key,p.relativize(f).toString().replace('\\','/')));
                        }
                    } else if (file.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                        try (ZipFile zip = new ZipFile(p.toFile())) {
                            var meta=zip.getEntry("gunpack.meta.json");
                            if (meta==null) continue;
                            String key;
                            try (var in=zip.getInputStream(meta)) { key=main(in); }
                            result.names.put(key,file);
                            zip.stream().forEach(e -> result.entry(key,e.getName()));
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    warning.accept("跳过无法读取的枪包来源 " + file + ": " + e.getMessage());
                }
            }
        } catch (IOException e) { throw new IllegalStateException("无法读取 tacz 目录",e); }
        return result;
    }
    private static String main(InputStream in) throws IOException {
        var json=JsonParser.parseString(new String(in.readNBytes(65536), StandardCharsets.UTF_8)).getAsJsonObject();
        String key=json.get("namespace").getAsString();
        if (!PackRules.valid(key)) throw new IllegalArgumentException("主命名空间无效");
        return key;
    }
    private void entry(String key,String path) {
        var m=ENTRY.matcher(path);
        if (m.matches()) owners.computeIfAbsent(m.group(2)+"/"+m.group(1)+":"+m.group(3),s->new TreeSet<>()).add(key);
    }
    Set<String> owners(boolean gun, String resource) {
        Set<String> found=owners.get((gun?"guns/":"attachments/")+resource);
        return found==null ? Set.of(resource.substring(0,resource.indexOf(':'))) : Collections.unmodifiableSet(found);
    }
    String display(String id) { return names.getOrDefault(id,"内置资源 / "+id); }
    boolean allowed(boolean gun, String resource, PackRules rules) {
        return owners(gun,resource).stream().allMatch(rules::permits);
    }
}
