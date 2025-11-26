package com.collaborative;

import javax.websocket.*;
import javax.websocket.server.ServerEndpoint;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import com.google.gson.Gson;

@ServerEndpoint("/collaborative")
public class WebSocketServer {
    // 静态存储（文件持久化，重启不丢失）
    private static final Set<Session> allSessions = ConcurrentHashMap.newKeySet();
    private static final Map<String, String> documentContents = new ConcurrentHashMap<>(); // docId -> content
    private static final Map<String, String> documentNames = new ConcurrentHashMap<>();    // docId -> name
    private static final Map<Session, String> sessionRoomMap = new ConcurrentHashMap<>();  // session -> docId
    private static final Gson gson = new Gson();
    private static final String DATA_FILE = "document_data.json"; // 持久化文件

    // 初始化：加载持久化数据
    static {
        loadDocumentData();
    }

    // 生成唯一DocID（与前端规则一致）
    private String generateDocId(String docName) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            md.update((docName + System.currentTimeMillis()).getBytes("UTF-8"));
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return "doc_" + sb.toString().substring(0, 16);
        } catch (NoSuchAlgorithmException | UnsupportedEncodingException e) {
            return "doc_" + System.currentTimeMillis();
        }
    }

    // 持久化数据到文件
    private static void saveDocumentData() {
        try {
            Map<String, Object> data = new HashMap<>();
            data.put("contents", documentContents);
            data.put("names", documentNames);

            FileWriter writer = new FileWriter(DATA_FILE);
            gson.toJson(data, writer);
            writer.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    // 从文件加载数据
    private static void loadDocumentData() {
        File file = new File(DATA_FILE);
        if (!file.exists()) return;

        try {
            FileReader reader = new FileReader(file);
            Map<String, Object> data = gson.fromJson(reader, HashMap.class);

            // 恢复文档内容
            if (data.get("contents") != null) {
                Map<String, String> contents = (Map<String, String>) data.get("contents");
                documentContents.putAll(contents);
            }

            // 恢复文档名称
            if (data.get("names") != null) {
                Map<String, String> names = (Map<String, String>) data.get("names");
                documentNames.putAll(names);
            }

            reader.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @OnOpen
    public void onOpen(Session session) {
        allSessions.add(session);
        System.out.println("新客户端连接: " + session.getId());
    }

    @OnMessage
    public void onMessage(String message, Session session) {
        try {
            Operation op = gson.fromJson(message, Operation.class);
            if (op == null) {
                sendToSession(session, createOperation("error", null, 0, "无效的操作格式", 0, null));
                return;
            }

            // 处理不同类型的操作
            switch (op.getType()) {

                case "join":
                    handleJoin(op, session);
                    break;
                case "save":
                    handleSave(op, session);
                    break;
                case "insert":
                case "delete":
                case "replace":
                    handleEditOperation(op, session);
                    break;
                case "createDoc":
                    handleCreateDoc(op, session);
                    break;
                case "getDoc":
                    sendDocumentContent(op.getDocId(), session);
                    break;
                default:
                    sendToSession(session, createOperation("error", op.getDocId(), 0, "未知的操作类型", 0, null));
            }
        } catch (Exception e) {
            System.err.println("消息处理错误: " + e.getMessage());
            sendToSession(session, createOperation("error", null, 0, "服务器处理失败", 0, null));
        }
    }

    @OnClose
    public void onClose(Session session) {
        allSessions.remove(session);
        sessionRoomMap.remove(session);
        System.out.println("客户端断开连接: " + session.getId());
    }

    @OnError
    public void onError(Session session, Throwable error) {
        System.err.println("WebSocket错误: " + error.getMessage());
    }

    // 处理加入文档（核心：根据URL中的docId返回对应内容）
    private void handleJoin(Operation op, Session session) {
        if (op.getDocId() == null || op.getDocId().isEmpty()) {
            sendToSession(session, createOperation("error", null, 0, "文档ID不能为空", 0, null));
            return;
        }

        // 记录会话与文档的关联
        sessionRoomMap.put(session, op.getDocId());

        // 获取文档内容（如果不存在则返回空）
        String content = documentContents.getOrDefault(op.getDocId(), "");
        String docName = documentNames.getOrDefault(op.getDocId(), "未命名文档");

        // 返回文档内容和名称
        Operation responseOp = createOperation("fullDoc", op.getDocId(), 0, content, 0, docName);
        sendToSession(session, responseOp);
    }

    // 处理保存文档
    private void handleSave(Operation op, Session session) {
        if (op.getDocId() == null || op.getText() == null) {
            sendToSession(session, createOperation("error", op.getDocId(), 0, "保存参数不完整", 0, null));
            return;
        }

        // 更新文档内容和名称
        documentContents.put(op.getDocId(), op.getText());
        if (op.getDocName() != null && !op.getDocName().isEmpty()) {
            documentNames.put(op.getDocId(), op.getDocName());
        }

        // 持久化数据
        saveDocumentData();

        // 返回保存成功确认
        sendToSession(session, createOperation("saveAck", op.getDocId(), 0, "文档保存成功", 0, null));
    }

    // 处理编辑操作（插入/删除/替换）
    private void handleEditOperation(Operation op, Session session) {
        if (op.getDocId() == null) return;

        String currentContent = documentContents.getOrDefault(op.getDocId(), "");
        String newContent = currentContent;

        // 根据操作类型更新内容
        switch (op.getType()) {
            case "insert":
                int insertPos = Math.min(Math.max(0, op.getPosition()), currentContent.length());
                newContent = currentContent.substring(0, insertPos) + op.getText() + currentContent.substring(insertPos);
                break;
            case "delete":
                int deletePos = Math.min(Math.max(0, op.getPosition()), currentContent.length());
                int end = Math.min(deletePos + op.getLength(), currentContent.length());
                newContent = currentContent.substring(0, deletePos) + currentContent.substring(end);
                break;
            case "replace":
                int replacePos = Math.min(Math.max(0, op.getPosition()), currentContent.length());
                int replaceEnd = Math.min(replacePos + op.getLength(), currentContent.length());
                newContent = currentContent.substring(0, replacePos) + op.getText() + currentContent.substring(replaceEnd);
                break;
        }

        // 更新并持久化
        documentContents.put(op.getDocId(), newContent);
        saveDocumentData();

        // 广播给房间内其他用户
        broadcastToRoom(op.getDocId(), op, session);
    }

    // 处理创建文档（支持上传Word后创建）
    private void handleCreateDoc(Operation op, Session session) {
        if (op.getDocId() == null) {
            op.setDocId(generateDocId(op.getDocName() != null ? op.getDocName() : "未命名文档"));
        }

        // 初始化文档内容和名称
        String initContent = op.getText() != null ? op.getText() : "";
        documentContents.put(op.getDocId(), initContent);

        if (op.getDocName() != null && !op.getDocName().isEmpty()) {
            documentNames.put(op.getDocId(), op.getDocName());
        } else {
            documentNames.put(op.getDocId(), "未命名文档");
        }

        // 持久化
        saveDocumentData();

        // 广播文档更新（可选，用于多用户实时感知）
        broadcastDocumentUpdate(op.getDocId(), initContent, documentNames.get(op.getDocId()));
    }

    // 发送文档内容
    private void sendDocumentContent(String docId, Session session) {
        if (docId == null) return;
        String content = documentContents.getOrDefault(docId, "");
        String docName = documentNames.getOrDefault(docId, "未命名文档");
        Operation op = createOperation("docContent", docId, 0, content, 0, docName);
        sendToSession(session, op);
    }

    // 广播文档更新给房间内用户
    private void broadcastDocumentUpdate(String docId, String content, String docName) {
        Operation op = createOperation("fullDoc", docId, 0, content, 0, docName);
        String json = gson.toJson(op);

        for (Session s : allSessions) {
            if (s.isOpen() && docId.equals(sessionRoomMap.get(s))) {
                try {
                    s.getBasicRemote().sendText(json);
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    // 广播操作到房间内其他用户
    private void broadcastToRoom(String docId, Operation op, Session excludeSession) {
        String json = gson.toJson(op);
        for (Session s : allSessions) {
            if (s.isOpen() && !s.equals(excludeSession) && docId.equals(sessionRoomMap.get(s))) {
                try {
                    s.getBasicRemote().sendText(json);
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    // 发送操作到指定会话
    private void sendToSession(Session session, Operation op) {
        if (session.isOpen()) {
            try {
                session.getBasicRemote().sendText(gson.toJson(op));
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    // 创建操作对象
    private Operation createOperation(String type, String docId, int position, String text, int length, String docName) {
        Operation op = new Operation();
        op.setType(type);
        op.setDocId(docId);
        op.setPosition(position);
        op.setText(text);
        op.setLength(length);
        op.setDocName(docName);
        return op;
    }

    // 操作实体类
    public static class Operation {
        private String docId;
        private String type;
        private int position;
        private String text;
        private int length;
        private String docName;

        // 无参构造器（Gson需要）
        public Operation() {}

        // Getters and Setters
        public String getDocId() { return docId; }
        public void setDocId(String docId) { this.docId = docId; }

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }

        public int getPosition() { return position; }
        public void setPosition(int position) { this.position = position; }

        public String getText() { return text; }
        public void setText(String text) { this.text = text; }

        public int getLength() { return length; }
        public void setLength(int length) { this.length = length; }

        public String getDocName() { return docName; }
        public void setDocName(String docName) { this.docName = docName; }
    }
}