package com.gamelist.service.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * RegionResolver 自动区域解析单元测试（文件不存在时只走文件名标签分支，不依赖 Spring 上下文）。
 */
class RegionResolverTest {

    private final RegionResolver resolver = new RegionResolver();

    // ==================== 手动选项归一 ====================

    @Test
    void testNormalizeRegionOption() {
        assertNull(RegionResolver.normalizeRegionOption(null));
        assertNull(RegionResolver.normalizeRegionOption(""));
        assertNull(RegionResolver.normalizeRegionOption("auto"));
        assertNull(RegionResolver.normalizeRegionOption("AUTO"));
        assertEquals("sp", RegionResolver.normalizeRegionOption("es"));
        assertEquals("sp", RegionResolver.normalizeRegionOption("ES"));
        assertEquals("wor", RegionResolver.normalizeRegionOption("WOR"));
        assertEquals("asi", RegionResolver.normalizeRegionOption("asi"));
        assertNull(RegionResolver.normalizeRegionOption("xx"));
    }

    // ==================== 文件名圆括号标签 ====================

    @Test
    void testParseEnglishTags() {
        assertEquals(List.of("eu"), resolver.parseRegionsFromFileName("Adventures of Lolo (Europe).nes"));
        assertEquals(List.of("us"), resolver.parseRegionsFromFileName("Contra (USA).nes"));
        assertEquals(List.of("jp"), resolver.parseRegionsFromFileName("Contra (Japan).nes"));
        assertEquals(List.of("wor"), resolver.parseRegionsFromFileName("Tetris (World).zip"));
        assertEquals(List.of("tw"), resolver.parseRegionsFromFileName("Game (Hong Kong).zip"));
        assertEquals(List.of("uk"), resolver.parseRegionsFromFileName("Game (United Kingdom).zip"));
        assertEquals(List.of("kr"), resolver.parseRegionsFromFileName("Game (South Korea).zip"));
        // ISO3 大写短码：Titlecase 视为语言忽略，全大写才命中区域
        assertEquals(List.of("fr"), resolver.parseRegionsFromFileName("Game (FRA).zip"));
        assertEquals(List.of(), resolver.parseRegionsFromFileName("Game (Fra).zip"));
    }

    @Test
    void testParseGoodToolsShortCodes() {
        assertEquals(List.of("jp"), resolver.parseRegionsFromFileName("Game (J).nes"));
        assertEquals(List.of("us"), resolver.parseRegionsFromFileName("Game (U).nes"));
        assertEquals(List.of("eu"), resolver.parseRegionsFromFileName("Game (E).nes"));
        assertEquals(List.of("wor"), resolver.parseRegionsFromFileName("Game (W).nes"));
        // 组合短码按字符顺序展开
        assertEquals(List.of("us", "eu"), resolver.parseRegionsFromFileName("Game (UE).bin"));
        assertEquals(List.of("jp", "us"), resolver.parseRegionsFromFileName("Game (JU).bin"));
        assertEquals(List.of("jp", "us", "eu"), resolver.parseRegionsFromFileName("Game (JUE).bin"));
    }

    @Test
    void testParseFullWidthAndChineseTags() {
        assertEquals(List.of("jp"), resolver.parseRegionsFromFileName("Game（日版）.zip"));
        assertEquals(List.of("jp", "us"), resolver.parseRegionsFromFileName("Game（J）（U）.zip"));
        assertEquals(List.of("us", "eu"), resolver.parseRegionsFromFileName("Game (美版) (欧版).zip"));
        assertEquals(List.of("jp", "us", "eu", "wor"), resolver.parseRegionsFromFileName("Game (日)(美)(欧)(世).zip"));
        assertEquals(List.of("kr", "tw"), resolver.parseRegionsFromFileName("Game (韩版) (港版).zip"));
        assertEquals(List.of("cn"), resolver.parseRegionsFromFileName("Game (国行).zip"));
    }

    @Test
    void testBracketAndNoiseIgnored() {
        // 方括号 / 方头括号内容一律不作为区域来源
        assertEquals(List.of("eu"), resolver.parseRegionsFromFileName("Game [USA] (Europe).zip"));
        assertEquals(List.of(), resolver.parseRegionsFromFileName("Game [USA].zip"));
        assertEquals(List.of(), resolver.parseRegionsFromFileName("Game 【日版】.zip"));
        // 噪声标签不识别
        assertEquals(List.of(), resolver.parseRegionsFromFileName(
                "Game (PAL) (NTSC-U) (Rev 1) (Beta) (Virtual Console) (WiiWare) (unknown) (MSU1) (Disc 1).zip"));
        // 裸词不认
        assertEquals(List.of(), resolver.parseRegionsFromFileName("Game_Japan_ROM.bin"));
        // 语言标记不认
        assertEquals(List.of(), resolver.parseRegionsFromFileName("Game (En,Fr,De) (简) (中文).zip"));
        assertEquals(List.of("eu"), resolver.parseRegionsFromFileName("Game (Europe) (English).zip"));
        assertEquals(List.of("wor"), resolver.parseRegionsFromFileName(
                "Akumajou Dracula (World) (Ja) (Castlevania Anniversary Collection).nes"));
        assertEquals(List.of("us"), resolver.parseRegionsFromFileName("Contra (USA) (En,Fr,De).nes"));
    }

    @Test
    void testEmptyInput() {
        assertTrue(resolver.parseRegionsFromFileName(null).isEmpty());
        assertTrue(resolver.parseRegionsFromFileName("").isEmpty());
        assertTrue(resolver.parseRegionsFromFileName("   ").isEmpty());
        assertTrue(resolver.parseRegionsFromFileName("NoTags.nes").isEmpty());
    }

    // ==================== 目标区域解析（手动 > 自动） ====================

    @Test
    void testResolveTargetRegionsManualAndAuto() {
        String path = "Z:\\roms\\nintendo\\Contra (Europe).nes";
        // 手动指定直接生效（含旧 es → sp 校准）
        assertEquals(List.of("jp"), resolver.resolveTargetRegions(path, null, "jp"));
        assertEquals(List.of("sp"), resolver.resolveTargetRegions(path, null, "es"));
        // auto / null → 文件名标签
        assertEquals(List.of("eu"), resolver.resolveTargetRegions(path, null, "auto"));
        assertEquals(List.of("eu"), resolver.resolveTargetRegions(path, null, null));
        // 文件不存在且编号系统不读头 → 文件名标签；无标签为空列表（调用方回退 wor）
        assertTrue(resolver.resolveTargetRegions("Z:\\roms\\NoTags.nes", 3, "auto").isEmpty());
        assertEquals("eu", resolver.resolvePrimaryRegion(path, null, "auto"));
        assertEquals("wor", resolver.resolvePrimaryRegion("Z:\\roms\\NoTags.nes", 3, "auto"));
    }

    // ==================== 语言 → 区域 / langue ====================

    @Test
    void testLanguageToRegion() {
        assertEquals("cn", RegionResolver.languageToRegion("cn"));
        assertEquals("cn", RegionResolver.languageToRegion("zh"));
        assertEquals("us", RegionResolver.languageToRegion("en"));
        assertEquals("jp", RegionResolver.languageToRegion("jp"));
        assertEquals("jp", RegionResolver.languageToRegion("ja"));
        assertEquals("kr", RegionResolver.languageToRegion("kr"));
        assertEquals("kr", RegionResolver.languageToRegion("ko"));
        assertEquals("se", RegionResolver.languageToRegion("se"));
        assertEquals("se", RegionResolver.languageToRegion("sv"));
        assertEquals("sp", RegionResolver.languageToRegion("es"));
        assertEquals("tw", RegionResolver.languageToRegion("tw"));
        assertEquals("wor", RegionResolver.languageToRegion(null));
        assertEquals("wor", RegionResolver.languageToRegion("unknown"));
    }

    @Test
    void testLanguageToLangue() {
        assertEquals("zh", RegionResolver.languageToLangue("cn"));
        assertEquals("zh", RegionResolver.languageToLangue("tw"));
        assertEquals("en", RegionResolver.languageToLangue("en"));
        assertEquals("ja", RegionResolver.languageToLangue("jp"));
        assertEquals("ko", RegionResolver.languageToLangue("kr"));
        assertEquals("es", RegionResolver.languageToLangue("es"));
        assertEquals("sv", RegionResolver.languageToLangue("se"));
        assertEquals("wor", RegionResolver.languageToLangue(null));
    }
}
