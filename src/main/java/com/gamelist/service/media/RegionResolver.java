package com.gamelist.service.media;

import java.io.File;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.gamelist.model.TermMapping;
import com.gamelist.service.TermMappingService;
import com.gamelist.util.CartridgeHeaderReader;
import com.gamelist.util.DiscSerialExtractor;
import com.gamelist.util.NgcHeaderReader;
import com.gamelist.util.SystemMatcher;

/**
 * ScreenScraper 区域解析器（自动区域 + 手动选项归一）。
 *
 * <p>解析优先级：<b>游戏编号/文件头 &gt; 文件名圆括号标签 &gt; 无结果（调用方回退 wor）</b>。
 * <ul>
 *   <li>编号/文件头：Wii/GC 6 位 disc ID 第 4 位、NDS/GBA/N64 末位、3DS product code 末位、
 *       PS1/PS2/PSP serial 前缀；其余平台不做编号定区。</li>
 *   <li>文件名标签：仅解析圆括号 {@code ()} / 全角 {@code （）} 内容；方括号 {@code []} / {@code 【】}
 *       与裸词不参与；语言标记（En/Ja/简/繁/中文…）与噪声标签（PAL/Rev 1/Virtual Console…）忽略。</li>
 *   <li>同义词表：内置默认表（与 ss-region-map.json 种子一致）+ {@code term_mapping(category=region)}
 *       覆盖（60 秒缓存），管理员可通过方言映射扩充。</li>
 * </ul>
 */
@Component
public class RegionResolver {

    private static final Logger logger = LoggerFactory.getLogger(RegionResolver.class);

    /** 区域选项「自动」（默认） */
    public static final String OPTION_AUTO = "auto";
    /** 无任何区域线索时的回退区域 */
    public static final String DEFAULT_REGION = "wor";
    /** term_mapping 中区域同义词分类名 */
    public static final String CATEGORY_REGION = "region";

    /** 合法 ScreenScraper 区域短名（medias 全量集合） */
    private static final Set<String> VALID_REGIONS = Set.of(
            "wor", "ss", "eu", "us", "jp", "fr", "de", "sp", "it", "br",
            "kr", "cn", "tw", "au", "uk", "se", "nl", "asi");

    /** 手动选项别名归一（旧版 es → SS 实际短名 sp） */
    private static final Map<String, String> MANUAL_ALIASES = Map.of("es", "sp");

    /** 文件名标签中视为「语言标记」而非区域的代码/词（Titlecase/lowercase 命中时忽略） */
    private static final Set<String> LANGUAGE_CODES = Set.of(
            "en", "eng", "english",
            "fr", "fra", "fre", "french",
            "de", "deu", "ger", "german",
            "es", "spa", "spanish",
            "it", "ita", "italian",
            "pt", "por", "portuguese",
            "ja", "jpn", "japanese",
            "ko", "kor", "korean",
            "zh", "zho", "chi", "chinese",
            "ru", "rus", "russian",
            "nl", "nld", "dut", "dutch",
            "pl", "pol", "polish",
            "sv", "swe", "swedish",
            "se", "sme", "sami",
            "uk", "ukr", "ukrainian",
            "cs", "ces", "cze", "czech",
            "da", "dan", "danish",
            "fi", "fin", "finnish",
            "no", "nor", "norwegian",
            "tr", "tur", "turkish",
            "ar", "ara", "arabic",
            "he", "heb", "hebrew",
            "th", "tha", "thai",
            "vi", "vie", "vietnamese",
            "id", "ind", "indonesian",
            "el", "ell", "greek",
            "ro", "ron", "romanian",
            "bg", "bul", "bulgarian",
            "hr", "hrv", "croatian",
            "sr", "srp", "serbian",
            "sk", "slk", "slovak",
            "sl", "slv", "slovenian",
            "lt", "lit", "lithuanian",
            "lv", "lav", "latvian",
            "et", "est", "estonian",
            "ca", "cat", "catalan",
            "eu", "eus", "basque",
            "gl", "glg", "galician",
            "is", "isl", "icelandic",
            "mk", "mkd", "macedonian",
            "sq", "sqi", "albanian",
            "hy", "hye", "armenian",
            "ka", "kat", "georgian",
            "az", "aze", "azerbaijani",
            "kk", "kaz", "kazakh",
            "uz", "uzb", "uzbek",
            "fa", "fas", "persian",
            "ur", "urd", "urdu",
            "hi", "hin", "hindi",
            "bn", "ben", "bengali",
            "ta", "tam", "tamil",
            "te", "tel", "telugu",
            "ml", "mal", "malayalam",
            "mr", "mar", "marathi",
            "gu", "guj", "gujarati",
            "pa", "pan", "punjabi",
            "si", "sin", "sinhala",
            "ne", "nep", "nepali",
            "km", "khm", "khmer",
            "lo", "lao",
            "my", "mya", "burmese",
            "mn", "mon", "mongolian",
            "bo", "bod", "tibetan",
            "ug", "uig", "uighur",
            "yi", "yid", "yiddish",
            "la", "lat", "latin",
            "eo", "epo", "esperanto",
            "ms", "msa", "malay",
            "tl", "tgl", "tagalog",
            "fil", "filipino",
            "sw", "swa", "swahili",
            "af", "afr", "afrikaans",
            "zu", "zul", "zulu",
            "xh", "xho", "xhosa",
            "yo", "yor", "yoruba",
            "ig", "ibo", "igbo",
            "ha", "hau", "hausa",
            "am", "amh", "amharic",
            "so", "som", "somali",
            "rw", "kin", "kinyarwanda",
            "sn", "sna", "shona",
            "st", "sot", "sotho",
            "tn", "tsn", "tswana",
            "ts", "tso", "tsonga",
            "ve", "ven", "venda",
            "nr", "nbl", "ndebele",
            "ss", "ssw", "siswati",
            "nd", "nde",
            "ny", "nya", "chichewa",
            "mg", "mlg", "malagasy",
            "ht", "hat", "haitian",
            "qu", "que", "quechua",
            "gn", "grn", "guarani",
            "ay", "aym", "aymara",
            "mi", "mao", "maori",
            "sm", "smo", "samoan",
            "haw", "hawaiian",
            "chr", "cherokee",
            "简", "繁", "中文", "简体", "繁体", "简体中文", "繁体中文",
            "日文", "英文", "韩文", "法文", "德文", "西文", "意文", "俄文");

    /** 内置同义词表：小写标签 → SS 区域短名 */
    private static final Map<String, String> DEFAULT_SYNONYMS = new LinkedHashMap<>();

    static {
        putSynonyms("wor", "world", "worldwide", "wor");
        putSynonyms("us", "usa", "us", "america", "united states");
        putSynonyms("eu", "europe", "eu", "eur");
        putSynonyms("jp", "japan", "jp", "jap", "jpn");
        putSynonyms("fr", "france", "fr", "fra");
        putSynonyms("de", "germany", "de", "deutschland", "deu", "ger");
        putSynonyms("sp", "spain", "sp", "espana", "españa", "esp");
        putSynonyms("it", "italy", "it", "italia", "ita");
        putSynonyms("br", "brazil", "br", "brasil", "bra");
        putSynonyms("kr", "korea", "kr", "south korea", "kor");
        putSynonyms("cn", "china", "cn", "chn");
        // 香港地区标签归入繁体中文区（SS 无 hk 短名）
        putSynonyms("tw", "taiwan", "tw", "hong kong", "hk", "twn");
        putSynonyms("au", "australia", "au", "aus");
        putSynonyms("uk", "united kingdom", "uk", "england", "gbr");
        putSynonyms("se", "sweden", "se", "swe");
        putSynonyms("nl", "netherlands", "nl", "holland", "nld");
        putSynonyms("asi", "asia", "asi");
        // 中文区域标签
        putSynonyms("jp", "日", "日版", "日本", "日本版");
        putSynonyms("us", "美", "美版", "美国", "美国版");
        putSynonyms("eu", "欧", "欧版", "欧洲", "欧洲版");
        putSynonyms("wor", "世", "世界", "世界版");
        putSynonyms("kr", "韩", "韩版", "韩国");
        putSynonyms("tw", "台", "台版", "台湾", "台灣", "港", "港版", "香港");
        putSynonyms("cn", "中国", "国行");
        putSynonyms("au", "澳洲", "澳大利亚");
        putSynonyms("uk", "英国");
        putSynonyms("fr", "法国");
        putSynonyms("de", "德国");
        putSynonyms("sp", "西班牙");
        putSynonyms("it", "意大利");
        putSynonyms("br", "巴西");
        putSynonyms("nl", "荷兰");
        putSynonyms("se", "瑞典");
        putSynonyms("asi", "亚洲");
    }

    private static void putSynonyms(String region, String... labels) {
        for (String label : labels) {
            DEFAULT_SYNONYMS.put(label, region);
        }
    }

    /** 文件名语言标记（小写）→ SS 区域短名：仅映射有对应 SS 区域的语种（用于名称选择 A1/A3） */
    private static final Map<String, String> LANGUAGE_MARKER_TO_REGION = new LinkedHashMap<>();

    static {
        putLanguageRegion("us", "en", "eng", "english", "英文", "英语", "英語");
        putLanguageRegion("jp", "ja", "jpn", "japanese", "日文", "日语", "日語", "日本語");
        putLanguageRegion("cn", "zh", "zho", "chi", "chinese", "zh-cn", "zh_cn",
                "中文", "简", "简体", "简体中文", "简中");
        putLanguageRegion("tw", "zh-tw", "zh_tw", "zh-hk", "zh_hk",
                "繁", "繁体", "繁体中文", "繁中", "繁體", "繁體中文");
        putLanguageRegion("fr", "fra", "fre", "french", "法文", "法语", "法語");
        putLanguageRegion("de", "deu", "ger", "german", "德文", "德语", "德語");
        putLanguageRegion("sp", "es", "spa", "spanish", "西文", "西班牙文", "西班牙语");
        putLanguageRegion("it", "ita", "italian", "意文", "意大利文", "意大利语");
        putLanguageRegion("kr", "ko", "kor", "korean", "韩文", "韩语", "韓文", "韓語");
        putLanguageRegion("ru", "rus", "russian", "俄文", "俄语", "俄語");
        putLanguageRegion("nl", "nld", "dut", "dutch", "荷兰文", "荷兰语");
        putLanguageRegion("pl", "pol", "polish", "波兰文", "波兰语");
        putLanguageRegion("se", "sv", "swe", "swedish", "瑞典文", "瑞典语");
        putLanguageRegion("pt", "por", "portuguese", "葡文", "葡萄牙文", "葡萄牙语");
    }

    private static void putLanguageRegion(String region, String... labels) {
        for (String label : labels) {
            LANGUAGE_MARKER_TO_REGION.put(label, region);
        }
    }

    /** Wii / GameCube 6 位 disc ID 第 4 位（index 3）区域码 */
    private static final Map<Character, String> DISC_ID_REGION = Map.ofEntries(
            Map.entry('E', "us"),
            Map.entry('J', "jp"),
            Map.entry('K', "kr"),
            Map.entry('P', "eu"),
            Map.entry('X', "eu"),
            Map.entry('D', "eu"),
            Map.entry('F', "eu"),
            Map.entry('Y', "eu"),
            Map.entry('S', "eu"),
            Map.entry('I', "eu"),
            Map.entry('H', "eu"),
            Map.entry('U', "eu"),
            Map.entry('M', "eu"),
            Map.entry('V', "eu"),
            Map.entry('L', "eu"));

    /** NDS / GBA / N64 编号末位区域码 */
    private static final Map<Character, String> CARTRIDGE_REGION = Map.ofEntries(
            Map.entry('J', "jp"),
            Map.entry('E', "us"),
            Map.entry('P', "eu"),
            Map.entry('X', "eu"),
            Map.entry('Y', "eu"),
            Map.entry('Z', "eu"),
            Map.entry('V', "eu"),
            Map.entry('W', "eu"),
            Map.entry('D', "de"),
            Map.entry('F', "fr"),
            Map.entry('I', "it"),
            Map.entry('S', "sp"),
            Map.entry('H', "nl"),
            Map.entry('K', "kr"),
            Map.entry('Q', "eu"),
            Map.entry('N', "eu"),
            Map.entry('U', "au"),
            Map.entry('C', "cn"));

    /** 3DS product code 末位区域码 */
    private static final Map<Character, String> N3DS_REGION = Map.ofEntries(
            Map.entry('J', "jp"),
            Map.entry('P', "eu"),
            Map.entry('E', "us"),
            Map.entry('K', "kr"),
            Map.entry('Z', "eu"),
            Map.entry('D', "de"),
            Map.entry('F', "fr"),
            Map.entry('S', "sp"),
            Map.entry('I', "sp"),
            Map.entry('X', "sp"),
            Map.entry('H', "nl"),
            Map.entry('N', "us"));

    private static final Pattern PAREN_GROUP = Pattern.compile("\\(([^()]*)\\)");
    private static final long OVERRIDE_TTL_MS = 60_000L;

    @Autowired(required = false)
    private TermMappingService termMappingService;

    private volatile Map<String, String> overrideCache = new LinkedHashMap<>();
    private volatile long overrideLoadedAt = 0L;

    // ==================== 对外入口 ====================

    /**
     * 归一化手动区域选项：null/空/auto → null（自动模式）；旧值 es → sp；非法值 → null（自动模式）。
     */
    public static String normalizeRegionOption(String regionOption) {
        if (regionOption == null) {
            return null;
        }
        String s = regionOption.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || OPTION_AUTO.equals(s)) {
            return null;
        }
        s = MANUAL_ALIASES.getOrDefault(s, s);
        return VALID_REGIONS.contains(s) ? s : null;
    }

    /**
     * 解析目标区域候选列表（按优先级排序）：
     * 手动指定有效区域 → 单元素列表；否则自动解析（编号/文件头 → 文件名标签 → 空列表）。
     */
    public List<String> resolveTargetRegions(String filePath, Integer systemId, String regionOption) {
        String manual = normalizeRegionOption(regionOption);
        if (manual != null) {
            return List.of(manual);
        }
        return resolveAutoRegions(filePath, systemId);
    }

    /** 解析首要区域（候选列表首个；无结果回退 wor） */
    public String resolvePrimaryRegion(String filePath, Integer systemId, String regionOption) {
        List<String> targets = resolveTargetRegions(filePath, systemId, regionOption);
        return targets.isEmpty() ? DEFAULT_REGION : targets.get(0);
    }

    /**
     * 构造名称取值区域优先级（去重保序）：
     * 目标区域（手动指定/编号文件头/文件名区域标签）→ 文件名语言标记区域 →
     * 界面语言对应区域（非 wor 时参与）→ wor → ss。
     * 界面语言仅在无目标区域/无语言标记线索时兜底（A1/A2/A3）。
     */
    public static List<String> buildNameRegionPriority(List<String> targetRegions,
                                                       List<String> fileLanguageRegions,
                                                       String preferredTextRegion) {
        List<String> out = new ArrayList<>();
        addAllUnique(out, targetRegions);
        addAllUnique(out, fileLanguageRegions);
        if (preferredTextRegion != null && !preferredTextRegion.isEmpty()
                && !DEFAULT_REGION.equals(preferredTextRegion)) {
            addUnique(out, preferredTextRegion);
        }
        addUnique(out, DEFAULT_REGION);
        addUnique(out, "ss");
        return out;
    }

    private static void addAllUnique(List<String> out, List<String> regions) {
        if (regions == null) {
            return;
        }
        for (String r : regions) {
            if (r != null && !r.isEmpty()) {
                addUnique(out, r);
            }
        }
    }

    /** 自动解析区域候选列表：编号/文件头 > 文件名圆括号标签 > 空列表 */
    public List<String> resolveAutoRegions(String filePath, Integer systemId) {
        String serialRegion = regionFromSerialOrHeader(filePath, systemId);
        if (serialRegion != null) {
            return List.of(serialRegion);
        }
        return parseRegionsFromFileName(filePath);
    }

    // ==================== 文件名标签解析 ====================

    /**
     * 从文件名圆括号/全角圆括号标签解析区域列表（按出现顺序去重）。
     * 方括号 [] / 【】 整段剔除，裸词不参与；语言标记与噪声标签忽略。
     */
    public List<String> parseRegionsFromFileName(String fileName) {
        List<String> out = new ArrayList<>();
        for (String token : extractParenTokens(fileName)) {
            parseToken(token, out);
        }
        return out;
    }

    /**
     * 从文件名圆括号/全角圆括号标签解析语言标记对应的区域列表（按出现顺序去重）。
     * 例：(World) (Ja) → [jp]；(En,Fr) → [us, fr]；中文简繁标记 简→cn、繁→tw。
     * 方括号 [] / 【】 整段剔除；区域标签（USA/World/Rev 1…）与单字母区域短码（J/U/E/W）不参与。
     */
    public List<String> parseLanguageRegionsFromFileName(String fileName) {
        List<String> out = new ArrayList<>();
        for (String token : extractParenTokens(fileName)) {
            String region = languageMarkerToRegion(token);
            if (region != null) {
                addUnique(out, region);
            }
        }
        return out;
    }

    /** 提取文件名圆括号/全角圆括号内所有标签 token（NFKC 归一、剥离 []/【】、按 [,，/] 切分，按出现顺序） */
    private List<String> extractParenTokens(String fileName) {
        List<String> tokens = new ArrayList<>();
        if (fileName == null || fileName.isBlank()) {
            return tokens;
        }
        String name = fileName;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        // 全角括号/全角字母数字统一为半角
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC);
        // 剥离方括号 / 方头括号整段，避免其中圆括号被误认
        normalized = normalized.replaceAll("\\[[^\\]]*\\]", " ").replaceAll("【[^】]*】", " ");
        Matcher matcher = PAREN_GROUP.matcher(normalized);
        while (matcher.find()) {
            String inner = matcher.group(1).trim();
            if (inner.isEmpty()) {
                continue;
            }
            for (String rawToken : inner.split("[,，/]")) {
                String token = rawToken.trim();
                if (!token.isEmpty()) {
                    tokens.add(token);
                }
            }
        }
        return tokens;
    }

    /** 语言标记 → SS 区域短名；非语言标记返回 null */
    private static String languageMarkerToRegion(String token) {
        if (token.length() == 1 && "JUWEjuwe".indexOf(token.charAt(0)) >= 0) {
            return null; // GoodTools 单字母是区域短码，不是语言标记
        }
        String key = token.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return LANGUAGE_MARKER_TO_REGION.get(key);
    }

    private void parseToken(String token, List<String> out) {
        String lower = token.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        // 单字符短码：J/U/E/W（其它单字符继续走同义词表，如中文 日/美/欧/世）
        if (token.length() == 1) {
            String single = expandSingleLetter(token.charAt(0));
            if (single != null) {
                addUnique(out, single);
                return;
            }
        }
        boolean upper = token.equals(token.toUpperCase(Locale.ROOT));
        // 语言标记：Titlecase/lowercase 命中语言代码时忽略（如 (En) (Ja) (Fr)）
        if (!upper && LANGUAGE_CODES.contains(lower)) {
            return;
        }
        // term_mapping 覆盖（归一化键与 TermMappingServiceImpl 一致）
        String normalizedKey = SystemMatcher.normalize(token);
        if (!normalizedKey.isEmpty()) {
            String override = overrides().get(normalizedKey);
            if (override != null) {
                addUnique(out, override);
                return;
            }
        }
        // 内置同义词表（如 usa/world/japan/europe/日版/美版）
        String direct = DEFAULT_SYNONYMS.get(lower);
        if (direct != null) {
            addUnique(out, direct);
            return;
        }
        // GoodTools 地区组合短码：UE / JU / JUE / UW ...
        if (lower.length() <= 4 && lower.matches("[juwe]+")) {
            for (int i = 0; i < token.length(); i++) {
                String single = expandSingleLetter(token.charAt(i));
                if (single != null) {
                    addUnique(out, single);
                }
            }
        }
    }

    private static String expandSingleLetter(char c) {
        switch (Character.toUpperCase(c)) {
            case 'J': return "jp";
            case 'U': return "us";
            case 'E': return "eu";
            case 'W': return "wor";
            default: return null;
        }
    }

    private static void addUnique(List<String> out, String region) {
        if (region != null && !out.contains(region)) {
            out.add(region);
        }
    }

    // ==================== 编号 / 文件头定区 ====================

    /** 从游戏编号/文件头解析区域；无法判定返回 null */
    public String regionFromSerialOrHeader(String filePath, Integer systemId) {
        if (filePath == null || filePath.isBlank() || systemId == null) {
            return null;
        }
        File file = new File(filePath);
        if (!file.isFile()) {
            return null;
        }
        try {
            switch (systemId) {
                case 16: // Wii：6 位 disc ID 第 4 位区域码
                    return regionFromDiscIdAt3(CartridgeHeaderReader.extractWiiDiscId(filePath));
                case 13: // GameCube：6 位 game ID 第 4 位区域码
                    return regionFromDiscIdAt3(NgcHeaderReader.extractSerial(filePath));
                case 15: // NDS
                case 12: // GBA
                case 14: // N64（country 字节在末位）
                    return regionFromCartridgeSerial(CartridgeHeaderReader.extractSerial(filePath, systemId), systemId);
                case 17: // 3DS product code 末位
                    return regionFrom3dsProductCode(CartridgeHeaderReader.extractSerial(filePath, systemId));
                case 57: // PS1
                case 58: // PS2
                case 61: // PSP
                    return regionFromPsSerial(DiscSerialExtractor.extract(file.getName(), systemId));
                default:
                    return null;
            }
        } catch (Exception e) {
            logger.debug("区域编号/文件头解析失败(忽略): systemId={}, file={}, err={}",
                    systemId, file.getName(), e.getMessage());
            return null;
        }
    }

    private static String regionFromDiscIdAt3(String discId) {
        if (discId == null || discId.length() < 4) {
            return null;
        }
        return DISC_ID_REGION.get(Character.toUpperCase(discId.charAt(3)));
    }

    private static String regionFromCartridgeSerial(String serial, int systemId) {
        if (serial == null || serial.isEmpty()) {
            return null;
        }
        char last = Character.toUpperCase(serial.charAt(serial.length() - 1));
        if (systemId == 14 && last == 'B') {
            return "br";
        }
        return CARTRIDGE_REGION.get(last);
    }

    private static String regionFrom3dsProductCode(String productCode) {
        if (productCode == null || productCode.isEmpty()) {
            return null;
        }
        char last = Character.toUpperCase(productCode.charAt(productCode.length() - 1));
        return N3DS_REGION.get(last);
    }

    private static String regionFromPsSerial(String serial) {
        if (serial == null || serial.length() < 4) {
            return null;
        }
        String prefix = serial.substring(0, 4).toUpperCase(Locale.ROOT);
        switch (prefix) {
            case "SLUS":
            case "SCUS":
            case "ULUS":
            case "UCUS":
            case "NPUH":
                return "us";
            case "SLPS":
            case "SCPS":
            case "SLPM":
            case "ULJS":
            case "ULJM":
            case "NPJH":
            case "NPJJ":
                return "jp";
            case "SLES":
            case "SCES":
            case "ULES":
            case "UCES":
            case "NPEH":
                return "eu";
            case "SLKA":
            case "ULKS":
                return "kr";
            default:
                // 其余 U 系（ULES/UCES 变体等）默认欧版
                return prefix.startsWith("U") ? "eu" : null;
        }
    }

    // ==================== 语言 → SS 文本区域 / langue ====================

    /**
     * 界面语种 → noms/dates 的 region 键取值（SS 真实短名：cn/us/jp/kr/se/sp/tw）。
     */
    public static String languageToRegion(String language) {
        if (language == null || language.isEmpty()) {
            return DEFAULT_REGION;
        }
        return switch (language.toLowerCase(Locale.ROOT)) {
            case "cn", "zh" -> "cn";
            case "en" -> "us";
            case "jp", "ja" -> "jp";
            case "fr" -> "fr";
            case "de" -> "de";
            case "es" -> "sp";
            case "it" -> "it";
            case "pt" -> "pt";
            case "kr", "ko" -> "kr";
            case "tw" -> "tw";
            case "ru" -> "ru";
            case "nl" -> "nl";
            case "pl" -> "pl";
            case "se", "sv" -> "se";
            default -> DEFAULT_REGION;
        };
    }

    /**
     * 界面语种 → synopsis/genres 的 langue 键取值（保留旧映射，供 langue 数组使用）。
     */
    public static String languageToLangue(String language) {
        if (language == null || language.isEmpty()) {
            return DEFAULT_REGION;
        }
        return switch (language.toLowerCase(Locale.ROOT)) {
            case "cn", "zh" -> "zh";
            case "en" -> "en";
            case "jp", "ja" -> "ja";
            case "fr" -> "fr";
            case "de" -> "de";
            case "es" -> "es";
            case "it" -> "it";
            case "pt" -> "pt";
            case "kr", "ko" -> "ko";
            case "tw" -> "zh";
            case "ru" -> "ru";
            case "nl" -> "nl";
            case "pl" -> "pl";
            case "se", "sv" -> "sv";
            default -> DEFAULT_REGION;
        };
    }

    // ==================== term_mapping 覆盖（60s 缓存） ====================

    private Map<String, String> overrides() {
        long now = System.currentTimeMillis();
        if (now - overrideLoadedAt < OVERRIDE_TTL_MS) {
            return overrideCache;
        }
        synchronized (this) {
            if (now - overrideLoadedAt < OVERRIDE_TTL_MS) {
                return overrideCache;
            }
            Map<String, String> loaded = new LinkedHashMap<>();
            try {
                if (termMappingService != null) {
                    List<TermMapping> rows = termMappingService.listByCategory(CATEGORY_REGION);
                    if (rows != null) {
                        for (TermMapping tm : rows) {
                            if (tm == null || tm.getSourceTerm() == null || tm.getTargetTerm() == null) {
                                continue;
                            }
                            String key = SystemMatcher.normalize(tm.getSourceTerm());
                            String target = normalizeRegionOption(tm.getTargetTerm());
                            if (!key.isEmpty() && target != null) {
                                loaded.putIfAbsent(key, target);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                logger.debug("加载 term_mapping region 覆盖失败(使用内置表): {}", e.getMessage());
            }
            overrideCache = loaded;
            overrideLoadedAt = now;
            return loaded;
        }
    }
}
