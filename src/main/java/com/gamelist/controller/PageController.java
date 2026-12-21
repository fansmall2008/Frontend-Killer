package com.gamelist.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 页面路由控制器
 * 负责将 Thymeleaf 模板渲染为 HTML 页面
 * 其他静态页面仍由 Spring Boot 的静态资源服务直接提供
 */
@Controller
public class PageController {

    /**
     * 根路径：模式选择页
     * 选择进入整理模式（/curator）、游戏模式（/gamemode）或未来的大屏幕模式
     */
    @GetMapping("/")
    public String modeSelect(Model model) {
        model.addAttribute("pageTitle", "MODE_SELECT");
        return "mode-select";
    }

    /**
     * 登录页：访问鉴权入口（AuthFilter 将未认证请求重定向至此）
     */
    @GetMapping("/login")
    public String login(Model model) {
        model.addAttribute("pageTitle", "LOGIN");
        return "login";
    }

    /**
     * 整理模式：首页仪表盘（原根路径首页）
     */
    @GetMapping("/curator")
    public String curatorIndex(Model model) {
        model.addAttribute("pageTitle", "DASHBOARD");
        return "index";
    }

    /**
     * 游戏模式：占位页（后续阶段实现）
     */
    @GetMapping("/gamemode")
    public String gameMode(Model model) {
        model.addAttribute("pageTitle", "GAMEMODE");
        return "gamemode";
    }

    /**
     * 游戏模式：播放页（独立页面加载 EmulatorJS 运行时并运行指定游戏）
     */
    @GetMapping("/gamemode/play/{gameId}")
    public String gameModePlay(@PathVariable("gameId") String gameId, Model model) {
        model.addAttribute("pageTitle", "GAMEMODE_PLAY");
        model.addAttribute("gameId", gameId);
        return "gamemode-play";
    }

    /**
     * 大屏幕模式：面向掌机 / DIY 街机 / 瘦客户端的全屏手柄导航界面
     * 复用游戏模式后端与播放页；?auto=1 用于 kiosk 直达并尝试自动全屏
     */
    @GetMapping("/bigscreen")
    public String bigScreen(Model model) {
        model.addAttribute("pageTitle", "BIGSCREEN");
        return "bigscreen";
    }

    /**
     * 数据导入页面
     */
    @GetMapping("/curator/data-import")
    public String dataImport(Model model) {
        model.addAttribute("pageTitle", "DATA_IMPORT");
        return "data-import";
    }

    /**
     * 平台管理页面
     */
    @GetMapping("/curator/platform-management")
    public String platformManagement(Model model) {
        model.addAttribute("pageTitle", "PLATFORM_MANAGEMENT");
        return "platform-management";
    }

    /**
     * 游戏列表页面
     */
    @GetMapping("/curator/game-list")
    public String gameList(Model model) {
        model.addAttribute("pageTitle", "GAME_LIST");
        return "game-list";
    }

    /**
     * 游戏编辑页面
     */
    @GetMapping("/curator/game-edit")
    public String gameEdit(Model model) {
        model.addAttribute("pageTitle", "GAME_EDIT");
        return "game-edit";
    }

    /**
     * 数据导出页面
     */
    @GetMapping("/curator/export")
    public String exportPage(Model model) {
        model.addAttribute("pageTitle", "EXPORT");
        return "export";
    }

    /**
     * 日志查看器页面
     */
    @GetMapping("/curator/log-viewer")
    public String logViewer(Model model) {
        model.addAttribute("pageTitle", "LOG_VIEWER");
        return "log-viewer";
    }

    /**
     * 媒体下载管理页面
     */
    @GetMapping("/curator/media-download")
    public String mediaDownload(Model model) {
        model.addAttribute("pageTitle", "MEDIA_DOWNLOAD");
        return "media-download";
    }

    /**
     * 合并冲突处理页面
     */
    @GetMapping("/curator/merge-conflicts")
    public String mergeConflicts(Model model) {
        model.addAttribute("pageTitle", "MERGE_CONFLICTS");
        return "merge-conflicts";
    }

    /**
     * 合并报告详情页面
     */
    @GetMapping("/curator/merge-report-details")
    public String mergeReportDetails(Model model) {
        model.addAttribute("pageTitle", "MERGE_REPORT_DETAILS");
        return "merge-report-details";
    }

    /**
     * 合并报告管理页面
     */
    @GetMapping("/curator/merge-reports")
    public String mergeReports(Model model) {
        model.addAttribute("pageTitle", "MERGE_REPORTS");
        return "merge-reports";
    }

    /**
     * 平台详情页面
     */
    @GetMapping("/curator/platform-details")
    public String platformDetails(Model model) {
        model.addAttribute("pageTitle", "PLATFORM_DETAILS");
        return "platform-details";
    }

    /**
     * 平台合并页面
     */
    @GetMapping("/curator/platform-merge")
    public String platformMerge(Model model) {
        model.addAttribute("pageTitle", "PLATFORM_MERGE");
        return "platform-merge";
    }

    /**
     * 刮削系统编辑页面
     */
    @GetMapping("/curator/scraper-system-edit")
    public String scraperSystemEdit(Model model) {
        model.addAttribute("pageTitle", "SCRAPER_SYSTEM_EDIT");
        return "scraper-system-edit";
    }

    /**
     * 刮削系统管理页面
     */
    @GetMapping("/curator/scraper-system-list")
    public String scraperSystemList(Model model) {
        model.addAttribute("pageTitle", "SCRAPER_SYSTEM_LIST");
        return "scraper-system-list";
    }

    /**
     * 系统设置页面
     */
    @GetMapping("/curator/system-settings")
    public String systemSettings(Model model) {
        model.addAttribute("pageTitle", "SYSTEM_SETTINGS");
        return "system-settings";
    }

    /**
     * 任务管理页面
     */
    @GetMapping("/curator/task-management")
    public String taskManagement(Model model) {
        model.addAttribute("pageTitle", "TASK_MANAGEMENT");
        return "task-management";
    }

    /**
     * 临时子集修改页面
     */
    @GetMapping("/curator/temp-subset-edit")
    public String tempSubsetEdit(Model model) {
        model.addAttribute("pageTitle", "TEMP_SUBSET_EDIT");
        return "temp-subset-edit";
    }

    /**
     * 数据库管理工具页面
     */
    @GetMapping("/curator/database-manager")
    public String databaseManager(Model model) {
        model.addAttribute("pageTitle", "DATABASE_MANAGER");
        return "database-manager";
    }

    /**
     * 关于与版权页面
     */
    @GetMapping("/curator/about")
    public String about(Model model) {
        model.addAttribute("pageTitle", "ABOUT");
        return "about";
    }

    /**
     * 工具箱页面
     */
    @GetMapping("/curator/tools")
    public String tools(Model model) {
        model.addAttribute("pageTitle", "TOOLS");
        return "tools";
    }
}
