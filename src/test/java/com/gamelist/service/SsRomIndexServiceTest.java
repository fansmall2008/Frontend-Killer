package com.gamelist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gamelist.mapper.GameManifestMapper;
import com.gamelist.mapper.SsRomIndexMapper;
import com.gamelist.model.SsRomIndex;

/**
 * 本地 ROM 索引服务测试（不依赖 Spring 上下文）：
 * 覆盖 manifest 展开（CRC 归一化/Hash 大写/区域/标记/系统ID）、resolveLocal 消歧与冲突判定。
 */
class SsRomIndexServiceTest {

    private SsRomIndexService service;
    private SsRomIndexMapper indexMapper;
    private GameManifestMapper manifestMapper;
    private final ObjectMapper om = new ObjectMapper();

    @BeforeEach
    void setUp() {
        service = new SsRomIndexService();
        indexMapper = mock(SsRomIndexMapper.class);
        manifestMapper = mock(GameManifestMapper.class);
        ReflectionTestUtils.setField(service, "ssRomIndexMapper", indexMapper);
        ReflectionTestUtils.setField(service, "gameManifestMapper", manifestMapper);
    }

    private static SsRomIndex row(long id, long ssGameId, Integer systemId, String crc, Long size, String filename, String regions) {
        SsRomIndex r = new SsRomIndex();
        r.setId(id);
        r.setSsGameId(ssGameId);
        r.setSystemId(systemId);
        r.setCrc32(crc);
        r.setRomSize(size);
        r.setRomFilename(filename);
        r.setRegions(regions);
        return r;
    }

    // ==================== indexManifest ====================

    @Test
    void indexManifestExpandsRomsAndNormalizesFields() throws Exception {
        String json = "{\"id\":\"100\",\"systeme\":{\"id\":\"3\"},\"roms\":["
                + "{\"id\":\"11\",\"romcrc\":\"0x00ABCDEF\",\"rommd5\":\"abcdef0123456789abcdef0123456789\","
                + "\"romsha1\":\"\",\"romsize\":\"65536\",\"romfilename\":\"Contra.nes\","
                + "\"regions\":{\"regions_shortname\":\"jp,us\"},\"romtype\":\"rom\",\"beta\":\"1\",\"demo\":\"0\"},"
                + "{\"id\":\"12\",\"romcrc\":\"\",\"rommd5\":\"\",\"romsha1\":\"\"}"
                + "]}";
        JsonNode jeu = om.readTree(json);

        int n = service.indexManifest(100L, jeu, null);

        assertEquals(1, n, "无任何哈希的 rom 应跳过");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SsRomIndex>> captor = ArgumentCaptor.forClass(List.class);
        verify(indexMapper).deleteBySsGameId(100L);
        verify(indexMapper).insertBatch(captor.capture());
        SsRomIndex saved = captor.getValue().get(0);
        assertEquals(100L, saved.getSsGameId());
        assertEquals(3, saved.getSystemId());
        assertEquals(11L, saved.getRomId());
        assertEquals("ABCDEF", saved.getCrc32(), "CRC 应去前导零并转大写");
        assertEquals("ABCDEF0123456789ABCDEF0123456789", saved.getMd5(), "MD5 应转大写");
        assertNull(saved.getSha1(), "空 sha1 应为 null");
        assertEquals(65536L, saved.getRomSize());
        assertEquals("Contra.nes", saved.getRomFilename());
        assertEquals("jp,us", saved.getRegions());
        assertEquals("rom", saved.getRomType());
        assertEquals("beta", saved.getRomFlags());
    }

    @Test
    void indexManifestFallsBackToProvidedSystemId() throws Exception {
        String json = "{\"id\":\"101\",\"roms\":{\"1\":{\"id\":\"21\",\"romcrc\":\"1234\",\"romsize\":\"10\"}}}";
        when(indexMapper.insertBatch(anyList())).thenReturn(1);

        int n = service.indexManifest(101L, om.readTree(json), 75);

        assertEquals(1, n);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SsRomIndex>> captor = ArgumentCaptor.forClass(List.class);
        verify(indexMapper).insertBatch(captor.capture());
        assertEquals(75, captor.getValue().get(0).getSystemId());
        assertEquals("1234", captor.getValue().get(0).getCrc32());
    }

    @Test
    void ensureIndexedSkipsWhenRowsExist() throws Exception {
        when(indexMapper.countBySsGameId(100L)).thenReturn(2);
        service.ensureIndexed(100L, om.readTree("{\"id\":\"100\"}"), null);
        verify(indexMapper).countBySsGameId(100L);
        verify(indexMapper, org.mockito.Mockito.never()).deleteBySsGameId(100L);
    }

    // ==================== resolveLocal ====================

    @Test
    void resolveLocalUniqueCandidate() {
        when(indexMapper.selectBySystemAndCrc32(eq(3), eq("ABCDEF")))
                .thenReturn(List.of(row(1, 555L, 3, "ABCDEF", 100L, "a.nes", "jp")));

        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "0x00abcdef", null, null, null, null);

        assertTrue(lr.isHit());
        assertFalse(lr.isConflict());
        assertEquals(555L, lr.getSelectedSsGameId());
        assertEquals(List.of(555L), lr.getCandidateSsGameIds());
    }

    @Test
    void resolveLocalFallsBackToMd5WhenCrcMisses() {
        when(indexMapper.selectBySystemAndCrc32(eq(3), anyString())).thenReturn(new ArrayList<>());
        SsRomIndex r = row(1, 777L, 3, null, null, null, null);
        r.setMd5("AABB");
        when(indexMapper.selectBySystemAndMd5(eq(3), eq("AABB"))).thenReturn(List.of(r));

        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "DEAD", "aabb", null, null, null);

        assertEquals(777L, lr.getSelectedSsGameId());
        assertFalse(lr.isConflict());
    }

    @Test
    void resolveLocalConflictWhenMultipleCandidatesUndisambiguated() {
        List<SsRomIndex> rows = List.of(
                row(1, 10L, 3, "ABCD", 100L, "Same.nes", "us"),
                row(2, 20L, 3, "ABCD", 200L, "Other.nes", "jp"));
        when(indexMapper.selectBySystemAndCrc32(eq(3), eq("ABCD"))).thenReturn(rows);

        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "ABCD", null, "Z:/roms/Unknown.nes", 999L, List.of("eu"));

        assertTrue(lr.isConflict());
        assertTrue(lr.isHit());
        assertNull(lr.getSelectedSsGameId());
        assertEquals(2, lr.getCandidateSsGameIds().size());
    }

    @Test
    void resolveLocalDisambiguatesByFileSize() {
        List<SsRomIndex> rows = List.of(
                row(1, 10L, 3, "ABCD", 100L, "A.nes", "us"),
                row(2, 20L, 3, "ABCD", 200L, "B.nes", "jp"));
        when(indexMapper.selectBySystemAndCrc32(eq(3), eq("ABCD"))).thenReturn(rows);

        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "ABCD", null, "Z:/roms/Unknown.nes", 200L, null);

        assertFalse(lr.isConflict());
        assertEquals(20L, lr.getSelectedSsGameId());
        assertEquals(List.of(20L), lr.getCandidateSsGameIds());
    }

    @Test
    void resolveLocalDisambiguatesByFileName() {
        List<SsRomIndex> rows = List.of(
                row(1, 10L, 3, "ABCD", 100L, "Same.nes", "us"),
                row(2, 20L, 3, "ABCD", 200L, "Other.nes", "jp"));
        when(indexMapper.selectBySystemAndCrc32(eq(3), eq("ABCD"))).thenReturn(rows);

        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "ABCD", null, "Z:\\roms\\nintendo\\OTHER.zip", 999L, null);

        assertFalse(lr.isConflict());
        assertEquals(20L, lr.getSelectedSsGameId(), "去扩展名忽略大小写后按 rom_filename 消歧");
    }

    @Test
    void resolveLocalDisambiguatesByTargetRegion() {
        List<SsRomIndex> rows = List.of(
                row(1, 10L, 3, "ABCD", 100L, "A.nes", "us"),
                row(2, 20L, 3, "ABCD", 200L, "B.nes", "jp,eu"));
        when(indexMapper.selectBySystemAndCrc32(eq(3), eq("ABCD"))).thenReturn(rows);

        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "ABCD", null, "Z:/roms/Unknown.nes", 999L, List.of("eu"));

        assertFalse(lr.isConflict());
        assertEquals(20L, lr.getSelectedSsGameId());
    }

    @Test
    void resolveLocalNoHitReturnsEmpty() {
        when(indexMapper.selectBySystemAndCrc32(eq(3), eq("FFFF"))).thenReturn(new ArrayList<>());
        when(indexMapper.selectBySystemAndMd5(eq(3), anyString())).thenReturn(new ArrayList<>());

        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "FFFF", "AA", null, null, null);

        assertFalse(lr.isHit());
        assertFalse(lr.isConflict());
        assertNull(lr.getSelectedSsGameId());
        assertTrue(lr.getCandidateSsGameIds().isEmpty());
    }

    @Test
    void resolveLocalInvalidCrcAndNoMd5ReturnsEmpty() {
        SsRomIndexService.LocalResolution lr = service.resolveLocal(3, "zz-not-hex", null, null, null, null);
        assertFalse(lr.isHit());
        assertTrue(lr.getCandidateSsGameIds().isEmpty());
    }

    @Test
    void normalizeBaseNameStripsPathAndExtension() {
        assertEquals("contra", SsRomIndexService.normalizeBaseName("Z:\\roms\\NES\\Contra.NES"));
        assertEquals("contra", SsRomIndexService.normalizeBaseName("/roms/nes/Contra.zip"));
        assertEquals("", SsRomIndexService.normalizeBaseName(null));
        assertEquals("", SsRomIndexService.normalizeBaseName("   "));
    }
}
