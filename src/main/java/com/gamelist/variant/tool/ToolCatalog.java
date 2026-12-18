package com.gamelist.variant.tool;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.gamelist.variant.ExternalToolSettings;

/**
 * 外部工具登记表：集中定义 chdman / ffmpeg / wit 的元数据。
 * <p>
 * 定位、试跑、版本读取由 {@link ToolLocator} 统一执行；这里只描述差异：
 * 可执行文件名、设置键、配置键、环境变量、参数与失败提示。
 */
@Component
public class ToolCatalog {

    public static final String CHDMAN = "chdman";
    public static final String FFMPEG = "ffmpeg";
    public static final String WIT = "wit";

    private final ToolSpec chdman;
    private final ToolSpec ffmpeg;
    private final ToolSpec wit;

    public ToolCatalog(@Value("${gamelist.chdman.path:}") String chdmanPath,
                       @Value("${gamelist.ffmpeg.path:}") String ffmpegPath,
                       @Value("${gamelist.wit.path:}") String witPath) {
        // chdman：试跑用 --version，版本行形如 `chdman - MAME 0.xxx`
        this.chdman = new ToolSpec(CHDMAN, "chdman", "chdman.exe", "chdman",
                ExternalToolSettings.CHDMAN_PATH, trim(chdmanPath), "CHDMAN",
                List.of("--version"), List.of("--help"),
                capture -> capture.firstLine().replace("chdman - ", "").trim(),
                "可能是缺依赖库或文件损坏");

        // ffmpeg：版本行形如 `ffmpeg version 4.2 Copyright ...`，只取版本号
        this.ffmpeg = new ToolSpec(FFMPEG, "ffmpeg", "ffmpeg.exe", "ffmpeg",
                ExternalToolSettings.FFMPEG_PATH, trim(ffmpegPath), "FFMPEG",
                List.of("-hide_banner", "-version"), List.of("-hide_banner", "-version"),
                ToolCatalog::parseFfmpegVersion,
                "可能是缺依赖库或文件损坏");

        // wit：Windows 版依赖同目录的 cygwin1.dll，只拷 exe 会拉不起来
        this.wit = new ToolSpec(WIT, "wit", "wit.exe", "wit",
                ExternalToolSettings.WIT_PATH, trim(witPath), "WIT",
                List.of("--version"), List.of("--version"),
                ToolLocator.Capture::firstLine,
                "常见原因：只拷了 wit.exe 没带同目录的 cygwin1.dll 等随附文件；应解压整个包而不是只拿单个 exe");
    }

    public ToolSpec chdman() {
        return chdman;
    }

    public ToolSpec ffmpeg() {
        return ffmpeg;
    }

    public ToolSpec wit() {
        return wit;
    }

    /** `ffmpeg version 4.2 Copyright ...` → `4.2` */
    private static String parseFfmpegVersion(ToolLocator.Capture capture) {
        String first = capture.firstLine();
        int at = first.indexOf("version ");
        return at >= 0 ? first.substring(at + "version ".length()).split("\\s+")[0] : first;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
