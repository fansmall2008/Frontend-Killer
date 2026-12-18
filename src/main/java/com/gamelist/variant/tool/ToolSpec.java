package com.gamelist.variant.tool;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * 一个外部命令行工具的元数据：去哪找、怎么试跑、怎么读版本、跑不起来怎么解释。
 * <p>
 * chdman / ffmpeg / wit 的定位顺序、空跑验证与版本读取完全同构，差异全部收敛在这里，
 * 具体封装类只保留各自的业务命令（createcd / toWav / copy）。
 *
 * @param id            工具标识（chdman / ffmpeg / wit），也是预检接口里的键
 * @param displayName   日志与界面里显示的名字
 * @param windowsName   Windows 下的可执行文件名
 * @param unixName      Linux / macOS 下的可执行文件名
 * @param settingsKey   界面设置落在 system_settings 的键
 * @param configPath    配置文件里的默认路径（gamelist.*.path），空串表示未配置
 * @param envVar        可指向可执行文件的环境变量名
 * @param smokeArgs     空跑验证参数（能启动并 5 秒内退出即视为可运行）
 * @param versionArgs   读取版本用的参数
 * @param versionParser 从命令输出里提取版本文本
 * @param failureHint   主程序能找到但跑不起来时的补充说明（缺什么、怎么修）
 */
public record ToolSpec(
        String id,
        String displayName,
        String windowsName,
        String unixName,
        String settingsKey,
        String configPath,
        String envVar,
        List<String> smokeArgs,
        List<String> versionArgs,
        Function<ToolLocator.Capture, String> versionParser,
        String failureHint) {

    /** 当前系统下应该找的可执行文件名 */
    public String executableName() {
        return isWindows() ? windowsName : unixName;
    }

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
