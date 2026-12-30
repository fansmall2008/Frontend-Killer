package com.gamelist.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.gamelist.model.Game;

/**
 * 媒体目录新布局（源优先命名空间）路径规则测试（刮削重写 P7）。
 */
class PathResolverTest {

    private static Game game(Long id, String path, Long ssGameId) {
        Game g = new Game();
        g.setId(id);
        g.setPath(path);
        g.setSsGameId(ssGameId);
        return g;
    }

    @Test
    void resolveGameMediaDir_usesSourceNamespaceAndSystemId() {
        Game g = game(1L, "roms/snes/Chrono Trigger.sfc", null);
        assertEquals(Path.of("./data/scraper/games/ss/82/87576").normalize(),
                PathResolver.resolveGameMediaDir(g, 82, "ss", "87576").normalize());
        assertEquals(Path.of("./data/scraper/games/tgdb/82/1234").normalize(),
                PathResolver.resolveGameMediaDir(g, 82, "tgdb", "1234").normalize());
        // 平台未绑定系统（null / <=0）→ unknown
        assertEquals(Path.of("./data/scraper/games/ss/unknown/87576").normalize(),
                PathResolver.resolveGameMediaDir(g, null, "ss", "87576").normalize());
        assertEquals(Path.of("./data/scraper/games/ss/unknown/87576").normalize(),
                PathResolver.resolveGameMediaDir(g, 0, "ss", "87576").normalize());
    }

    @Test
    void resolveGameMediaDir_fallsBackToLocalWhenSourceIdMissing() {
        Game g = game(1L, "roms/snes/Chrono Trigger.sfc", null);
        Path viaMissingId = PathResolver.resolveGameMediaDir(g, 82, "ss", null);
        Path local = PathResolver.resolveLocalMediaDir(g, 82);
        assertEquals(Path.of("./data/scraper/games/local/82/Chrono Trigger").normalize(), local.normalize());
        assertEquals(local.normalize(), viaMissingId.normalize());
        // source 为空同样回退 local
        assertEquals(local.normalize(), PathResolver.resolveGameMediaDir(g, 82, "", "87576").normalize());
        // 无系统号 → local/unknown/{stem}
        assertEquals(Path.of("./data/scraper/games/local/unknown/Chrono Trigger").normalize(),
                PathResolver.resolveLocalMediaDir(g, null).normalize());
    }

    @Test
    void legacyResolveGameMediaDir_mapsToNewLayoutBySsMatchState() {
        Game matched = game(1L, "roms/snes/Chrono Trigger.sfc", 87576L);
        assertEquals(Path.of("./data/scraper/games/ss/82/87576").normalize(),
                PathResolver.resolveGameMediaDir(matched, 82).normalize());
        Game unmatched = game(2L, "roms/snes/Foo (USA).sfc", null);
        assertEquals(Path.of("./data/scraper/games/local/82/Foo (USA)").normalize(),
                PathResolver.resolveGameMediaDir(unmatched, 82).normalize());
    }

    @Test
    void extractGameStem_handlesSeparatorsAndMissingPath() {
        assertEquals("My Game", PathResolver.extractGameStem(game(1L, "roms\\snes\\My Game.sfc", null)));
        assertEquals("NoExt", PathResolver.extractGameStem(game(2L, "roms/snes/NoExt", null)));
        assertEquals("42", PathResolver.extractGameStem(game(42L, null, null)));
    }
}
