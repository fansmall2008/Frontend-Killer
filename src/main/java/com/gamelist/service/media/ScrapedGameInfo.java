package com.gamelist.service.media;

/**
 * resolve 产出的游戏文字信息（已按 language 规则完成取值提取）。
 * 写入哪些字段由执行器按 fieldsToUpdate / preserveLocalData 决定。
 */
public class ScrapedGameInfo {

    /** 源侧游戏 ID（SS=jeu.id） */
    private String sourceGameId;

    private String name;
    private String translatedName;
    private String desc;
    private String translatedDesc;
    private String developer;
    private String publisher;
    private String genre;
    private String genreid;
    private String players;
    private Double rating;
    private String releasedate;
    private String parentRom;
    /** 由 rom_db 匹配提取的光盘 serial（写回 game.disc_serial） */
    private String discSerial;

    /** 源侧游戏 ID 的数字形式（SS 用于写 game.ssGameId） */
    public Long sourceGameIdLong() {
        if (sourceGameId == null || sourceGameId.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(sourceGameId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public String getSourceGameId() {
        return sourceGameId;
    }

    public void setSourceGameId(String sourceGameId) {
        this.sourceGameId = sourceGameId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTranslatedName() {
        return translatedName;
    }

    public void setTranslatedName(String translatedName) {
        this.translatedName = translatedName;
    }

    public String getDesc() {
        return desc;
    }

    public void setDesc(String desc) {
        this.desc = desc;
    }

    public String getTranslatedDesc() {
        return translatedDesc;
    }

    public void setTranslatedDesc(String translatedDesc) {
        this.translatedDesc = translatedDesc;
    }

    public String getDeveloper() {
        return developer;
    }

    public void setDeveloper(String developer) {
        this.developer = developer;
    }

    public String getPublisher() {
        return publisher;
    }

    public void setPublisher(String publisher) {
        this.publisher = publisher;
    }

    public String getGenre() {
        return genre;
    }

    public void setGenre(String genre) {
        this.genre = genre;
    }

    public String getGenreid() {
        return genreid;
    }

    public void setGenreid(String genreid) {
        this.genreid = genreid;
    }

    public String getPlayers() {
        return players;
    }

    public void setPlayers(String players) {
        this.players = players;
    }

    public Double getRating() {
        return rating;
    }

    public void setRating(Double rating) {
        this.rating = rating;
    }

    public String getReleasedate() {
        return releasedate;
    }

    public void setReleasedate(String releasedate) {
        this.releasedate = releasedate;
    }

    public String getParentRom() {
        return parentRom;
    }

    public void setParentRom(String parentRom) {
        this.parentRom = parentRom;
    }

    public String getDiscSerial() {
        return discSerial;
    }

    public void setDiscSerial(String discSerial) {
        this.discSerial = discSerial;
    }
}
