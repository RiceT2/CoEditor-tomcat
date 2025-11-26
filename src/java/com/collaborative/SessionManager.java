package com.collaborative;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import javax.websocket.Session;

public class SessionManager {
    // 存储房间和会话的映射
    private static final Set<Session> sessions = Collections.synchronizedSet(new HashSet<>());

    // 添加会话
    public static void addSession(Session session) {
        sessions.add(session);
    }

    // 移除会话
    public static void removeSession(Session session) {
        sessions.remove(session);
    }

    // 获取所有会话
    public static Set<Session> getSessions() {
        return new HashSet<>(sessions);
    }

    // 获取在线用户数量
    public static int getUserCount() {
        return sessions.size();
    }
}