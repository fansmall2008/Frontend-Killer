package com.gamelist.agent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.annotation.PreDestroy;

/**
 * Agent 控制通道（SSE）会话管理，契约见 {@code docs/agent-api-v1.md} 4.12 节：
 * <ul>
 *   <li>每台设备同一时刻只保留一个活跃控制流；新连接建立时关闭旧连接</li>
 *   <li>连接建立后立即推送 {@code connected} 事件</li>
 *   <li>无事件时每 15 秒发送一条 SSE 注释行保活（{@code : ping}）</li>
 *   <li>离线期间指令不排队：只有 {@link #sendCommand} 时设备控制流在线才会下发</li>
 * </ul>
 */
@Service
public class AgentControlService {

    private static final Logger logger = LoggerFactory.getLogger(AgentControlService.class);

    /** 保活注释行发送间隔（秒） */
    private static final long PING_INTERVAL_SECONDS = 15L;

    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<Long, SseEmitter> sessions = new ConcurrentHashMap<>();
    private final ScheduledExecutorService pinger = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "agent-control-ping");
        thread.setDaemon(true);
        return thread;
    });

    public AgentControlService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        pinger.scheduleWithFixedDelay(this::pingSafely, PING_INTERVAL_SECONDS, PING_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
    }

    /** 建立设备控制流：替换并关闭同设备旧连接，立即发送 connected 事件 */
    public SseEmitter openStream(long deviceId) {
        SseEmitter emitter = new SseEmitter(0L);
        SseEmitter previous = sessions.put(deviceId, emitter);
        if (previous != null) {
            logger.info("Agent 设备建立新的控制流，关闭旧连接: deviceId={}", deviceId);
            try {
                previous.complete();
            } catch (Exception ignored) {
                // 旧连接可能已断开
            }
        }
        emitter.onCompletion(() -> removeSession(deviceId, emitter));
        emitter.onTimeout(() -> removeSession(deviceId, emitter));
        emitter.onError(e -> removeSession(deviceId, emitter));
        try {
            Map<String, Object> connected = new LinkedHashMap<>();
            connected.put("serverTime", System.currentTimeMillis());
            connected.put("protocol", AgentLibraryService.PROTOCOL);
            String json = objectMapper.writeValueAsString(connected);
            emitter.send(SseEmitter.event().name("connected").data(json, MediaType.TEXT_PLAIN));
            logger.info("Agent 控制流已连接: deviceId={}", deviceId);
        } catch (Exception e) {
            logger.warn("Agent 控制流建立失败: deviceId={}, {}", deviceId, e.getMessage());
            removeSession(deviceId, emitter);
            emitter.completeWithError(e);
        }
        return emitter;
    }

    /** 设备是否已连接控制流 */
    public boolean isOnline(long deviceId) {
        return sessions.containsKey(deviceId);
    }

    /**
     * 通过设备控制流下发一条指令（发送 {@code command} 事件）。
     *
     * @return true 已写出；false 设备未连接或写出失败（失败时会移除并关闭该控制流）
     */
    public boolean sendCommand(long deviceId, Map<String, Object> command) {
        SseEmitter emitter = sessions.get(deviceId);
        if (emitter == null) {
            return false;
        }
        try {
            String json = objectMapper.writeValueAsString(command);
            synchronized (emitter) {
                if (sessions.get(deviceId) != emitter) {
                    return false;
                }
                emitter.send(SseEmitter.event().name("command").data(json, MediaType.TEXT_PLAIN));
            }
            return true;
        } catch (Exception e) {
            logger.warn("Agent 控制指令下发失败，关闭控制流: deviceId={}, {}", deviceId, e.getMessage());
            if (sessions.remove(deviceId, emitter)) {
                try {
                    emitter.completeWithError(e);
                } catch (Exception ignored) {
                    // 连接已断开
                }
            }
            return false;
        }
    }

    /** 主动关闭指定设备的控制流（如设备吊销） */
    public void disconnect(long deviceId) {
        SseEmitter emitter = sessions.remove(deviceId);
        if (emitter != null) {
            logger.info("主动关闭 Agent 控制流: deviceId={}", deviceId);
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 连接已断开
            }
        }
    }

    /** 关闭全部控制流（如关闭游戏服务开关），不停止保活调度器 */
    public void disconnectAll() {
        for (Long deviceId : sessions.keySet().toArray(new Long[0])) {
            disconnect(deviceId);
        }
    }

    @PreDestroy
    public void shutdown() {
        pinger.shutdownNow();
        disconnectAll();
    }

    private void removeSession(long deviceId, SseEmitter emitter) {
        if (sessions.remove(deviceId, emitter)) {
            logger.info("Agent 控制流已断开: deviceId={}", deviceId);
        }
    }

    private void pingSafely() {
        try {
            pingAll();
        } catch (Exception e) {
            logger.debug("Agent 控制流保活异常: {}", e.getMessage());
        }
    }

    private void pingAll() {
        for (Map.Entry<Long, SseEmitter> entry : sessions.entrySet()) {
            long deviceId = entry.getKey();
            SseEmitter emitter = entry.getValue();
            try {
                synchronized (emitter) {
                    if (sessions.get(deviceId) != emitter) {
                        continue;
                    }
                    emitter.send(SseEmitter.event().comment(" ping"));
                }
            } catch (Exception e) {
                logger.debug("Agent 控制流保活失败，移除会话: deviceId={}, {}", deviceId, e.getMessage());
                if (sessions.remove(deviceId, emitter)) {
                    try {
                        emitter.completeWithError(e);
                    } catch (Exception ignored) {
                        // 连接已断开
                    }
                }
            }
        }
    }
}
