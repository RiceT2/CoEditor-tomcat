package com.collaborative;

import java.util.*;
import javax.websocket.Session;

public class RoomManager {
    // 房间名 -> 该房间的会话集合
    private static final Map<String, Set<Session>> roomSessions =
            Collections.synchronizedMap(new HashMap<>());

    // 房间名 -> 该房间的文档内容
    private static final Map<String, String> roomDocuments =
            Collections.synchronizedMap(new HashMap<>());

    // 添加会话到房间
    public static void addSessionToRoom(String room, Session session) {
        roomSessions.computeIfAbsent(room, k -> Collections.synchronizedSet(new HashSet<>())).add(session);
        // 初始化房间文档（如果不存在）
        roomDocuments.putIfAbsent(room, "");
    }

    // 从房间移除会话
    public static void removeSessionFromRoom(String room, Session session) {
        Set<Session> sessions = roomSessions.get(room);
        if (sessions != null) {
            sessions.remove(session);
            // 如果房间为空，清除文档节省内存
            if (sessions.isEmpty()) {
                roomSessions.remove(room);
                roomDocuments.remove(room);
            }
        }
    }

    // 获取房间内的所有会话
    public static Set<Session> getSessionsInRoom(String room) {
        return roomSessions.getOrDefault(room, Collections.emptySet());
    }

    // 获取房间文档内容
    public static String getDocumentInRoom(String room) {
        return roomDocuments.getOrDefault(room, "");
    }

    // 更新房间文档内容
    public static void updateDocumentInRoom(String room, String content) {
        roomDocuments.put(room, content);
    }

    // 获取房间内的用户数量
    public static int getUserCountInRoom(String room) {
        Set<Session> sessions = roomSessions.get(room);
        return sessions == null ? 0 : sessions.size();
    }

    // 获取会话所在的房间
    public static String getRoomForSession(Session session) {
        for (Map.Entry<String, Set<Session>> entry : roomSessions.entrySet()) {
            if (entry.getValue().contains(session)) {
                return entry.getKey();
            }
        }
        return null;
    }
}