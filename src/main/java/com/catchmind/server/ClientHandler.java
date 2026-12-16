package com.catchmind.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

public class ClientHandler implements Runnable {
    private static final RoomManager roomManager = new RoomManager();

    private static final int CANVAS_MAX_X = 799;
    private static final int CANVAS_MAX_Y = 499;
    private static final Set<String> ALLOWED_COLORS = Set.of(
        "#FF0000", "#FFA500", "#FFFF00",
        "#008000", "#0000FF", "#000080",
        "#800080", "#FFFFFF", "#000000"
    );
    private static final Set<Integer> ALLOWED_PEN_WIDTHS = Set.of(2, 4, 8);
    private static final int ERASER_WIDTH = 16;
    private static final String ERASER_COLOR = "#FFFFFF";

    private final Socket socket;
    private final SessionManager sessionManager;
    private final ServerMain serverGui;
    private BufferedReader in;
    private PrintWriter out;

    private int userId = -1;
    private String nickname = null;
    private int currentRoomId = -1;

    public ClientHandler(Socket socket, SessionManager sessionManager, ServerMain serverGui) {
        this.socket = socket;
        this.sessionManager = sessionManager;
        this.serverGui = serverGui;
    }

    @Override
    public void run() {
        try {
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

            String line;
            while ((line = in.readLine()) != null) {
                System.out.println("[Recv from " + (nickname != null ? nickname : socket.getRemoteSocketAddress()) + "] " + line);
                handleMessage(line.trim());
            }
        } catch (IOException e) {
            System.out.println("[Server] 클라이언트 연결 끊김: " + (nickname != null ? nickname : socket.getRemoteSocketAddress()));
        } finally {
            cleanup();
        }
    }

    private void handleMessage(String message) {
        if (message.isEmpty()) return;

        String[] tokens = message.split("\\|", 2);
        String command = tokens[0];

        switch (command) {
            case "LOGIN" -> {
                if (tokens.length < 2 || tokens[1].isBlank()) {
                    sendMessage("ERROR|INVALID_NICKNAME");
                    return;
                }
                if (this.nickname != null) {
                    sendMessage("ERROR|ALREADY_LOGGED_IN");
                    return;
                }

                String requestedNickname = tokens[1].trim();
                if (requestedNickname.contains("|") || requestedNickname.contains("\n") || requestedNickname.contains("\r")) {
                    sendMessage("ERROR|INVALID_NICKNAME");
                    return;
                }

                int assignedId = sessionManager.registerUser(requestedNickname, this);

                if (assignedId == -1) {
                    sendMessage("ERROR|NICKNAME_TAKEN");
                } else {
                    this.userId = assignedId;
                    this.nickname = requestedNickname;

                    sendMessage("LOGIN_OK");
                    sessionManager.broadcastLobbyUsers();

                    if (serverGui != null) {
                        serverGui.appendLog(nickname + "님이 입장했습니다.");
                    }
                    System.out.println("[Server] 로그인 성공: ID=" + userId + ", Nickname=" + nickname);
                }
            }

            case "LIST_ROOMS" -> {
                sendMessage(roomManager.buildRoomsMessage());
            }

            case "CREATE_ROOM" -> handleCreateRoom(message);

            case "JOIN_ROOM" -> {
                if (this.nickname == null) {
                    sendMessage("ERROR|NOT_LOGGED_IN");
                    return;
                }
                if (tokens.length < 2 || tokens[1].isBlank()) {
                    sendMessage("ERROR|ROOM_NOT_FOUND");
                    return;
                }
                if (this.currentRoomId != -1) {
                    sendMessage("ERROR|ALREADY_IN_ROOM");
                    return;
                }

                int targetRoomId;
                try {
                    targetRoomId = Integer.parseInt(tokens[1].trim());
                } catch (NumberFormatException e) {
                    sendMessage("ERROR|ROOM_NOT_FOUND");
                    return;
                }

                RoomManager.JoinResult joinResult = roomManager.joinRoom(targetRoomId, this);
                if (joinResult != RoomManager.JoinResult.SUCCESS) {
                    sendMessage("ERROR|" + joinResult.name());
                    return;
                }

                sessionManager.broadcastLobbyUsers();

                Room room = roomManager.getRoom(targetRoomId);
                if (serverGui != null && room != null) {
                    serverGui.appendLog(nickname + "님이 [" + room.getRoomName() + "] 방에 입장했습니다.");
                }
            }

            case "LEAVE_ROOM" -> {
                if (this.currentRoomId == -1) {
                    sendMessage("ERROR|NOT_IN_ROOM");
                    return;
                }
                int prevRoomId = this.currentRoomId;
                this.currentRoomId = -1;

                sendMessage("LEAVE_OK");
                sessionManager.broadcastLobbyUsers();
                roomManager.leaveRoom(prevRoomId, this);
                sessionManager.broadcastRoomsToLobby(roomManager.buildRoomsMessage());
            }

            case "START_GAME" -> {
                if (this.currentRoomId == -1) {
                    sendMessage("ERROR|NOT_IN_ROOM");
                    return;
                }
                Room room = roomManager.getRoom(this.currentRoomId);
                if (room == null) {
                    sendMessage("ERROR|NOT_IN_ROOM");
                    return;
                }
                String error = room.startGame(this);
                if (error != null) {
                    sendMessage(error);
                } else if (serverGui != null) {
                    serverGui.appendLog("[" + room.getRoomName() + "] 게임 시작 (" + nickname + ")");
                }
            }

            case "CHAT" -> {
                if (this.currentRoomId == -1) {
                    sendMessage("ERROR|NOT_IN_ROOM");
                    return;
                }
                if (tokens.length < 2) return;
                Room room = roomManager.getRoom(this.currentRoomId);
                if (room != null) {
                    boolean blockedOrCorrect = room.handleChatGuess(this, tokens[1]);
                    if (!blockedOrCorrect) {
                        room.broadcast("CHAT|" + this.nickname + "|" + tokens[1]);
                    }
                }
            }

            case "DRAW" -> handleDraw(message);

            case "CLEAR" -> handleClear(message);

            default -> sendMessage("ERROR|UNKNOWN_COMMAND");
        }
    }

    private void handleCreateRoom(String message) {
        if (this.nickname == null) {
            sendMessage("ERROR|NOT_LOGGED_IN");
            return;
        }
        if (this.currentRoomId != -1) {
            sendMessage("ERROR|ALREADY_IN_ROOM");
            return;
        }

        // CREATE_ROOM|<방 이름>|<모드>|<테마>
        String[] parts = message.split("\\|", -1);
        if (parts.length < 2) {
            sendMessage("ERROR|INVALID_ROOM_NAME");
            return;
        }

        String roomName = parts[1].trim();
        if (roomName.isEmpty() || roomName.contains("\n") || roomName.contains("\r")) {
            sendMessage("ERROR|INVALID_ROOM_NAME");
            return;
        }

        if (parts.length < 3) {
            sendMessage("ERROR|INVALID_GAME_MODE");
            return;
        }

        String modeToken = parts[2].trim().toUpperCase(Locale.ROOT);
        Room.GameMode gameMode;
        try {
            gameMode = Room.GameMode.valueOf(modeToken);
        } catch (IllegalArgumentException e) {
            sendMessage("ERROR|INVALID_GAME_MODE");
            return;
        }

        if (parts.length < 4) {
            sendMessage("ERROR|INVALID_THEME");
            return;
        }

        if (parts.length > 4) {
            sendMessage("ERROR|INVALID_THEME");
            return;
        }

        String rawTheme = parts[3].trim();
        String normalizedTheme;
        if (gameMode == Room.GameMode.NORMAL || gameMode == Room.GameMode.SPEED) {
            if (!"NONE".equalsIgnoreCase(rawTheme)) {
                sendMessage("ERROR|INVALID_THEME");
                return;
            }
            normalizedTheme = "NONE";
        } else {
            if (rawTheme.isEmpty() || "NONE".equalsIgnoreCase(rawTheme)) {
                sendMessage("ERROR|INVALID_THEME");
                return;
            }
            var parsedTheme = WordBank.Theme.fromCode(rawTheme);
            if (parsedTheme.isEmpty()) {
                sendMessage("ERROR|INVALID_THEME");
                return;
            }
            normalizedTheme = parsedTheme.get().name();
        }

        Room created = roomManager.createRoom(roomName, gameMode, normalizedTheme, this);
        this.currentRoomId = created.getRoomId();

        // 게임방 내부 메시지(PLAYERS, SCORES)보다 ROOM_CREATED를 먼저 전송
        sendMessage("ROOM_CREATED|" + created.getRoomId() + "|" + created.getGameMode().name() + "|" + created.getTheme());
        sessionManager.broadcastLobbyUsers();
        sessionManager.broadcastRoomsToLobby(roomManager.buildRoomsMessage());

        created.broadcast(created.buildPlayersMessage());
        created.broadcast(created.buildScoresMessage());

        if (serverGui != null) {
            serverGui.appendLog(nickname + "님이 방 생성: [" + created.getRoomId() + "] " + roomName
                    + " (" + created.getGameMode().name() + "/" + created.getTheme() + ")");
        }
    }

    private void handleDraw(String message) {
        if (this.currentRoomId == -1) {
            sendMessage("ERROR|NOT_IN_ROOM");
            return;
        }
        Room room = roomManager.getRoom(this.currentRoomId);
        if (room == null) {
            sendMessage("ERROR|NOT_IN_ROOM");
            return;
        }

        String[] parts = message.split("\\|");
        if (parts.length != 8) {
            sendMessage("ERROR|INVALID_DRAW_REQUEST");
            return;
        }

        int roundId, x1, y1, x2, y2, width;
        try {
            roundId = Integer.parseInt(parts[1].trim());
            x1 = Integer.parseInt(parts[2].trim());
            y1 = Integer.parseInt(parts[3].trim());
            x2 = Integer.parseInt(parts[4].trim());
            y2 = Integer.parseInt(parts[5].trim());
            width = Integer.parseInt(parts[7].trim());
        } catch (NumberFormatException e) {
            sendMessage("ERROR|INVALID_DRAW_REQUEST");
            return;
        }

        if (!room.isPlaying() || !room.isRoundActive() || roundId != room.getCurrentRound()) {
            sendMessage("ERROR|ROUND_NOT_ACTIVE");
            return;
        }

        if (!room.isCurrentDrawer(this)) {
            sendMessage("ERROR|NOT_DRAWER");
            return;
        }

        String color = parts[6].trim().toUpperCase();

        if (x1 < 0 || x1 > CANVAS_MAX_X || x2 < 0 || x2 > CANVAS_MAX_X
                || y1 < 0 || y1 > CANVAS_MAX_Y || y2 < 0 || y2 > CANVAS_MAX_Y) {
            sendMessage("ERROR|INVALID_DRAW_REQUEST");
            return;
        }

        boolean validPen = ALLOWED_COLORS.contains(color) && ALLOWED_PEN_WIDTHS.contains(width);
        boolean validEraser = ERASER_COLOR.equals(color) && width == ERASER_WIDTH;
        if (!validPen && !validEraser) {
            sendMessage("ERROR|INVALID_DRAW_REQUEST");
            return;
        }

        room.broadcast("DRAW_NOTIFY|" + roundId + "|" + x1 + "|" + y1 + "|" + x2 + "|" + y2 + "|" + color + "|" + width);
    }

    private void handleClear(String message) {
        if (this.currentRoomId == -1) {
            sendMessage("ERROR|NOT_IN_ROOM");
            return;
        }
        Room room = roomManager.getRoom(this.currentRoomId);
        if (room == null) {
            sendMessage("ERROR|NOT_IN_ROOM");
            return;
        }

        String[] parts = message.split("\\|");
        if (parts.length != 2) {
            sendMessage("ERROR|INVALID_DRAW_REQUEST");
            return;
        }

        int roundId;
        try {
            roundId = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException e) {
            sendMessage("ERROR|INVALID_DRAW_REQUEST");
            return;
        }

        if (!room.isPlaying() || !room.isRoundActive() || roundId != room.getCurrentRound()) {
            sendMessage("ERROR|ROUND_NOT_ACTIVE");
            return;
        }

        if (!room.isCurrentDrawer(this)) {
            sendMessage("ERROR|NOT_DRAWER");
            return;
        }

        room.broadcast("CLEAR_NOTIFY|" + roundId);
    }

    public void sendMessage(String message) {
        if (out != null) {
            out.println(message);
        }
    }

    public int getUserId() {
        return userId;
    }

    public String getNickname() {
        return nickname;
    }

    public int getCurrentRoomId() {
        return currentRoomId;
    }

    public void setCurrentRoomId(int currentRoomId) {
        this.currentRoomId = currentRoomId;
    }

    private void cleanup() {
        int prevRoomId = this.currentRoomId;
        this.currentRoomId = -1;

        if (this.nickname != null) {
            sessionManager.removeUser(this.nickname);
            sessionManager.broadcastLobbyUsers();
            if (serverGui != null) {
                serverGui.appendLog(this.nickname + "님이 퇴장했습니다.");
            }
        }
        if (prevRoomId != -1) {
            roomManager.leaveRoom(prevRoomId, this);
            sessionManager.broadcastRoomsToLobby(roomManager.buildRoomsMessage());
        }
        try {
            if (in != null) in.close();
            if (out != null) out.close();
            if (socket != null && !socket.isClosed()) socket.close();
        } catch (IOException e) {
            System.err.println("[Server] 리소스 정리 중 오류: " + e.getMessage());
        }
    }
}