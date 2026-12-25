package com.hzy.lupai.client.road;

import com.hzy.lupai.road.RoadData;
import com.hzy.lupai.road.RoadData.Snapshot;
import com.hzy.lupai.road.RoadData.Template;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** 道路模板预设文件库：与路牌读取预设一样按本地文件夹管理，模板以压缩 NBT 保存。 */
final class RoadTemplateLibrary {
    static final String EXT = ".lupai.road";
    private static final String INITIAL_EXPORT_MARKER = ".initial-export-v1";

    private RoadTemplateLibrary() {
    }

    static Path root() {
        Path dir = FMLPaths.CONFIGDIR.get().resolve("lupai").resolve("road_templates");
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
        }
        return dir;
    }

    static boolean isTemplateFile(Path path) {
        return path != null && Files.isRegularFile(path) && path.getFileName().toString().endsWith(EXT);
    }

    static Template read(Path file) throws IOException {
        CompoundTag root = NbtIo.readCompressed(file.toFile());
        Snapshot snapshot = RoadData.decode(root);
        if (snapshot.templates().size() != 1) {
            throw new IOException("模板文件必须且只能包含一个道路模板");
        }
        return snapshot.templates().get(0);
    }

    static void write(Path file, Template template) throws IOException {
        Path parent = file.getParent();
        if (parent != null) Files.createDirectories(parent);
        CompoundTag root = RoadData.encode(new Snapshot(0L, List.of(template), List.of()));
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        NbtIo.writeCompressed(root, tmp.toFile());
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String fileName(Template template) {
        String name = template.name() == null ? "道路模板" : template.name().trim();
        if (name.isEmpty()) name = "道路模板";
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (name.length() > 80) name = name.substring(0, 80);
        return name + EXT;
    }

    static Path writeUnique(Path dir, Template template) throws IOException {
        Files.createDirectories(dir);
        String base = fileName(template);
        String stem = base.substring(0, base.length() - EXT.length());
        Path dst = dir.resolve(base);
        int n = 2;
        while (Files.exists(dst)) {
            dst = dir.resolve(stem + " (" + n++ + ")" + EXT);
        }
        write(dst, template);
        return dst;
    }

    /** 第一次改用文件预设库时，把世界已有模板复制出来；之后删除文件不会被自动补回。 */
    static void exportInitialTemplates(Snapshot snapshot) {
        Path root = root();
        try {
            Files.createDirectories(root);
            Path marker = root.resolve(INITIAL_EXPORT_MARKER);
            if (Files.exists(marker)) return;
            List<String> existing = new ArrayList<>();
            try (var stream = Files.walk(root)) {
                stream.filter(RoadTemplateLibrary::isTemplateFile).forEach(file -> {
                    try {
                        existing.add(read(file).name());
                    } catch (Throwable ignored) {
                    }
                });
            }
            for (Template template : snapshot.templates()) {
                if (existing.contains(template.name())) continue;
                write(root.resolve(fileName(template)), template);
            }
            Files.writeString(marker, "road template file library v1\n");
        } catch (Throwable ignored) {
        }
    }

    static void rememberCaptured(Template template) {
        if (template == null) return;
        try {
            Path root = root();
            Path dst = root.resolve(fileName(template));
            if (!Files.exists(dst)) {
                write(dst, template);
            }
        } catch (Throwable ignored) {
        }
    }

    static Path importFile(Path source, Path dir) throws IOException {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IOException("找不到模板文件: " + source);
        }
        Template template = read(source);
        Files.createDirectories(dir);
        Path dst = dir.resolve(fileName(template));
        if (Files.exists(dst)) {
            int n = 2;
            String stem = dst.getFileName().toString();
            stem = stem.substring(0, stem.length() - EXT.length());
            do {
                dst = dir.resolve(stem + " (" + n++ + ")" + EXT);
            } while (Files.exists(dst));
        }
        Files.copy(source, dst, StandardCopyOption.REPLACE_EXISTING);
        try {
            read(dst);
        } catch (Throwable t) {
            Files.deleteIfExists(dst);
            throw t;
        }
        return dst;
    }

    static void delete(Path file) throws IOException {
        if (!isTemplateFile(file)) {
            throw new IOException("请选择模板文件");
        }
        Files.deleteIfExists(file);
    }
}
