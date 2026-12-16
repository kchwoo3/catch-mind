package com.catchmind.server;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** 게임방을 등록하고 참가자 입퇴장과 방 목록 메시지를 관리한다. */
public class RoomManager {
    public enum JoinResult {
        SUCCESS,
        ROOM_NOT_FOUND,
        ROOM_FULL,
        GAME_IN_PROGRESS
    }

    private final Map<Integer, Room> rooms = new ConcurrentHashMap<>();
    private final AtomicInteger nextRoomId = new AtomicInteger(1);

    public Room createRoom(String roomName, Room.GameMode gameMode, String theme, ClientHandler host) {
        int id = nextRoomId.getAndIncrement();
        Room room = new Room(id, roomName, gameMode, theme);
        room.addPlayer(host);
        rooms.put(id, room);
        return room;
    }

    public JoinResult joinRoom(int roomId, ClientHandler player) {
        Room room = rooms.get(roomId);
        if (room == null) {
            return JoinResult.ROOM_NOT_FOUND;
        }

        // 진행 상태와 정원을 확인한 뒤 참가자를 추가하는 전체 과정을 같은 잠금으로 묶는다.
        synchronized (room) {
            if (room.isPlaying()) {
                return JoinResult.GAME_IN_PROGRESS;
            }
            if (room.isFull()) {
                return JoinResult.ROOM_FULL;
            }

            room.addPlayer(player);
            player.setCurrentRoomId(roomId);
            // 입장자의 게임방 화면이 명단과 점수 메시지보다 먼저 준비되도록 응답한다.
            player.sendMessage("JOIN_OK|" + roomId + "|" + room.getGameMode().name() + "|" + room.getTheme());

            room.broadcast(room.buildPlayersMessage());
            room.broadcast(room.buildScoresMessage());
            room.broadcast("CHAT_NOTIFY|" + player.getNickname() + "님이 입장했습니다.");

            return JoinResult.SUCCESS;
        }
    }

    public void leaveRoom(int roomId, ClientHandler player) {
        Room room = rooms.get(roomId);
        if (room == null) return;

        boolean becameEmpty;
        synchronized (room) {
            ClientHandler prevHost = room.getHost();
            room.removePlayer(player);
            becameEmpty = room.isEmpty();

            if (!becameEmpty) {
                ClientHandler newHost = room.getHost();
                boolean hostChanged = (prevHost != null && prevHost.equals(player) && newHost != null);

                room.broadcast(room.buildPlayersMessage());
                if (hostChanged) {
                    room.broadcast("CHAT_NOTIFY|" + newHost.getNickname() + "님이 새로운 방장이 되었습니다.");
                }

                room.broadcast("CHAT_NOTIFY|" + player.getNickname() + "님이 퇴장했습니다.");
                room.onPlayerLeftPostNotify();
            }
        }

        // 마지막 참가자가 나가면 목록에서 방을 제거해 다음 조회에 빈방이 남지 않게 한다.
        if (becameEmpty) {
            rooms.remove(roomId);
        }
    }

    public Room getRoom(int roomId) {
        return rooms.get(roomId);
    }

    // ROOMS에는 방마다 ID, 제목, 모드, 테마를 같은 순서로 기록한다.
    public String buildRoomsMessage() {
        if (rooms.isEmpty()) {
            return "ROOMS";
        }
        StringBuilder sb = new StringBuilder("ROOMS");
        for (Room room : rooms.values()) {
            sb.append("|").append(room.getRoomId())
              .append("|").append(room.getRoomName())
              .append("|").append(room.getGameMode().name())
              .append("|").append(room.getTheme());
        }
        return sb.toString();
    }
}