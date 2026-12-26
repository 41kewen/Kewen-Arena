package moe.kewen.ffa;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;

/** 写入校验通过后才切换内存状态，外部手改后要求先 reload。 */
final class ArenaStore {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private record Data(int version, List<ArenaBook.Site> points, PackRules teamPacks) {
        Data {
            if (version!=1 || teamPacks==null || points==null)
                throw new IllegalArgumentException("kewen-arenas.json 缺少字段或版本不为 1");
            points=List.copyOf(points);
        }
    }
    private final Path file;
    private ArenaBook maps;
    private PackRules rules;
    private String original;
    ArenaBook maps() { return maps; }
    PackRules rules() { return rules; }

    ArenaStore(Path file) throws IOException {
        this.file=file;
        if (!Files.exists(file)) save(new ArenaBook(List.of()),PackRules.open());
        else {
            original=Files.readString(file,StandardCharsets.UTF_8);
            Data data=parse(original);
            maps=new ArenaBook(data.points);
            rules=data.teamPacks;
        }
    }
    private static Data parse(String text) {
        JsonObject json=JsonParser.parseString(text).getAsJsonObject();
        if (!json.has("teamPacks") || !json.getAsJsonObject("teamPacks").has("allowList")
                || !json.getAsJsonObject("teamPacks").get("allowList").isJsonPrimitive()
                || !json.getAsJsonObject("teamPacks").getAsJsonPrimitive("allowList").isBoolean())
            throw new IllegalArgumentException("缺少布尔值 teamPacks.allowList");
        for (var e:json.getAsJsonArray("points")) {
            var p=e.getAsJsonObject().getAsJsonObject("spawn");
            for (String k:List.of("x","y","z","yaw","pitch"))
                if (!p.has(k) || !p.get(k).isJsonPrimitive() || !p.getAsJsonPrimitive(k).isNumber())
                    throw new IllegalArgumentException("出生点缺少数值 " + k);
        }
        return JSON.fromJson(json, Data.class);
    }
    void save(ArenaBook next,PackRules policy) throws IOException {
        String text=JSON.toJson(new Data(1,next.sites(),policy))+"\n";
        Data check=parse(text);
        if (!check.points.equals(next.sites()) || !policy.equals(check.teamPacks))
            throw new IOException("存盘校验失败，未改动原文件");
        Files.createDirectories(file.getParent());
        if (original!=null && (!Files.isRegularFile(file) || !original.equals(Files.readString(file,StandardCharsets.UTF_8))))
            throw new IOException("文件已被外部修改，请先 /ffa admin reload");
        if (original==null && Files.exists(file)) throw new IOException("文件已存在，请重载配置");
        Path temp=Files.createTempFile(file.getParent(),"kewen-arenas-",".tmp");
        try {
            Files.writeString(temp,text,StandardCharsets.UTF_8);
            if (original!=null) Files.copy(file,file.resolveSibling(file.getFileName()+".bak"),StandardCopyOption.REPLACE_EXISTING);
            try { Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(temp);
        }
        original=text; maps=next; rules=policy;
    }
}
