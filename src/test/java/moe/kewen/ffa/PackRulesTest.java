package moe.kewen.ffa;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class PackRulesTest {
    @TempDir Path dir;
    @Test void allowAndBlockModeAreExplicitAndImmutable() {
        var original=PackRules.open();var blocked=original.toggle("extra",false);
        assertTrue(original.permits("extra"));assertFalse(blocked.permits("extra"));
        assertTrue(blocked.permits("new_pack"));assertTrue(blocked.toggle("extra",true).permits("extra"));
        var strict=new PackRules(true,List.of("tacz","tacz"));
        assertTrue(strict.permits("tacz"));assertFalse(strict.permits("extra"));
        assertEquals(1,strict.ids().size());
        assertTrue(strict.toggle("extra",true).permits("extra"));
        assertFalse(strict.toggle("tacz",false).permits("tacz"));
        assertThrows(IllegalArgumentException.class,()->new PackRules(true,List.of("bad:path")));
    }
    @Test void allNamespacesOfOneZipAndItsAttachmentsFollowPhysicalPack() throws Exception {
        var root=dir.resolve("tacz");Files.createDirectories(root);
        try (var out=new ZipOutputStream(Files.newOutputStream(root.resolve("Real Pack.zip")))) {
            for (String path:List.of("gunpack.meta.json","data/sfms/index/guns/one.json",
                    "data/erode/index/guns/two.json","data/erode/index/attachments/scopes/three.json")) {
                out.putNextEntry(new ZipEntry(path));out.write("{\"namespace\":\"sfms\"}".getBytes(StandardCharsets.UTF_8));out.closeEntry();
            }
        }
        PackSources s=PackSources.scan(root,msg->fail(msg));
        var rules=PackRules.open().toggle("sfms",false);
        assertEquals("Real Pack.zip",s.display("sfms"));
        assertFalse(s.allowed(true,"sfms:one",rules));assertFalse(s.allowed(true,"erode:two",rules));
        assertFalse(s.allowed(false,"erode:scopes/three",rules));
        assertTrue(s.allowed(true,"erode:other",rules));
        assertTrue(s.allowed(true,"erode:two",new PackRules(true,List.of("sfms"))));
    }
    @Test void ambiguousIdsNeverBypassDisabledPackAndBackupsAreIgnored() throws Exception {
        for (String ns:List.of("a","b","unused")) {
            var root=dir.resolve(ns.equals("unused")?"backups":"tacz").resolve(ns);
            Files.createDirectories(root.resolve("data/rsws/index/guns"));
            Files.writeString(root.resolve("gunpack.meta.json"),"{\"namespace\":\""+ns+"\"}");
            Files.writeString(root.resolve("data/rsws/index/guns/example.json"),"{}");
        }
        PackSources s=PackSources.scan(dir.resolve("tacz"),msg->fail(msg));
        assertEquals(Set.of("a","b"),s.owners(true,"rsws:example"));
        assertFalse(s.allowed(true,"rsws:example",PackRules.open().toggle("b",false)));
        assertFalse(s.allowed(true,"rsws:example",new PackRules(true,List.of("b"))));
        assertTrue(s.allowed(true,"rsws:example",new PackRules(true,List.of("b","a"))));
    }
}
