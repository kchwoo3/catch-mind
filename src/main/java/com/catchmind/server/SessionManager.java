package com.catchmind.server;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** 닉네임을 현재 접속에 연결하고 대기실 목록을 갱신한다. */
public class SessionManager {
    private final Map<String, ClientHandler> activeSessions = new ConcurrentHashMap<>();
    private final AtomicInteger idGenerator = new AtomicInteger(1);

    // 중복 확인과 등록을 묶어 같은 닉네임의 동시 로그인 요청을 직렬화한다.
    public synchronized int registerUser(String nickname, ClientHandler handler) {
        if (nickname == null || nickname.isBlank() || activeSessions.containsKey(nickname)) {
            return -1;
        }
        int userId = idGenerator.getAndIncrement();
        activeSessions.put(nickname, handler);
        return userId;
    }

    public void removeUser(String nickname) {
        if (nickname != null) {
            activeSessions.remove(nickname);
            System.out.println("[SessionManager] 세션 정리 완료: " + nickname + " (현재 접속자: " + activeSessions.size() + "명)");
        }
    }

    public void broadcast(String message) {
        for (ClientHandler client : activeSessions.values()) {
            client.sendMessage(message);
        }
    }

    // 게임방에 입장하지 않은 세션만 대기실 목록에 포함하고 전송 대상으로 삼는다.
    public void broadcastLobbyUsers() {
        StringBuilder sb = new StringBuilder("LOBBY_USERS");
        for (ClientHandler client : activeSessions.values()) {
            if (client.getCurrentRoomId() == -1 && client.getNickname() != null) {
                sb.append("|").append(client.getNickname());
            }
        }
        String msg = sb.toString();
        for (ClientHandler client : activeSessions.values()) {
            if (client.getCurrentRoomId() == -1) {
                client.sendMessage(msg);
            }
        }
    }

    public void broadcastRoomsToLobby(String roomsMessage) {
        for (ClientHandler client : activeSessions.values()) {
            if (client.getCurrentRoomId() == -1) {
                client.sendMessage(roomsMessage);
            }
        }
    }
}