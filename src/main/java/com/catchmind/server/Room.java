package com.catchmind.server;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CopyOnWriteArrayList;

/** 한 게임방의 참가자, 라운드 진행과 누적 점수를 관리한다. */
public class Room {
    public static final int MAX_PLAYERS = 4;
    public static final int MIN_PLAYERS_TO_START = 3;

    public static final int NORMAL_TOTAL_ROUNDS = 12;
    public static final int NORMAL_ROUND_DURATION_SECONDS = 140;
    public static final int NORMAL_HINT_TRIGGER_SECONDS = 40;

    public static final int SPEED_TOTAL_ROUNDS = 6;
    public static final int SPEED_ROUND_DURATION_SECONDS = 60;
    public static final int SPEED_HINT_TRIGGER_SECONDS = 20;

    public static final int ROUND_TRANSITION_SECONDS = 3;
    public static final int ROUND_CANCEL_DELAY_SECONDS = 3;

    public enum GameMode {
        NORMAL,
        SPEED,
        THEME
    }

    private record PlayerScore(String nickname, int score) {}

    private final int roomId;
    private final String roomName;
    private final GameMode gameMode;
    private final String theme; // NORMAL/SPEED: "NONE", THEME: 10개 테마 코드 중 하나
    private final WordBank wordBank = new WordBank();
    private final List<ClientHandler> players = new CopyOnWriteArrayList<>();

    private volatile boolean playing = false;
    private int currentRound = 0;
    // 표시용 라운드 번호와 달리 재대결이나 같은 라운드 재시작 때도 새 ID를 부여한다.
    private int currentRoundId = 0;
    private int drawerIndex = -1;
    private ClientHandler currentDrawer = null;
    private String currentWord = null;
    private int remainingSeconds = 0;
    private volatile boolean roundActive = false;
    private boolean pendingDrawerLeft = false;

    private final Map<String, Integer> scores = new LinkedHashMap<>();
    private final Map<String, Integer> roundStartScores = new LinkedHashMap<>();
    private final List<String> correctOrder = new ArrayList<>();
    private final Set<String> correctNicknames = new HashSet<>();

    private Timer gameTimer;

    public Room(int roomId, String roomName) {
        this(roomId, roomName, GameMode.NORMAL, "NONE");
    }

    public Room(int roomId, String roomName, GameMode gameMode, String theme) {
        this.roomId = roomId;
        this.roomName = roomName;
        this.gameMode = (gameMode != null) ? gameMode : GameMode.NORMAL;
        this.theme = (theme != null && !theme.isBlank()) ? theme : "NONE";
    }

    public int getRoomId() {
        return roomId;
    }

    public String getRoomName() {
        return roomName;
    }

    public GameMode getGameMode() {
        return gameMode;
    }

    public String getTheme() {
        return theme;
    }

    public int getTotalRounds() {
        return (gameMode == GameMode.SPEED) ? SPEED_TOTAL_ROUNDS : NORMAL_TOTAL_ROUNDS;
    }

    public int getRoundDurationSeconds() {
        return (gameMode == GameMode.SPEED) ? SPEED_ROUND_DURATION_SECONDS : NORMAL_ROUND_DURATION_SECONDS;
    }

    public int getHintTriggerSeconds() {
        return (gameMode == GameMode.SPEED) ? SPEED_HINT_TRIGGER_SECONDS : NORMAL_HINT_TRIGGER_SECONDS;
    }

    public boolean isPlaying() {
        return playing;
    }

    public boolean isRoundActive() {
        return roundActive;
    }

    public int getCurrentRound() {
        return currentRoundId;
    }

    public boolean isCurrentDrawer(ClientHandler client) {
        return client != null && client.equals(currentDrawer);
    }

    public boolean isFull() {
        return players.size() >= MAX_PLAYERS;
    }

    public ClientHandler getHost() {
        return players.isEmpty() ? null : players.get(0);
    }

    public boolean isHost(ClientHandler client) {
        return client != null && client.equals(getHost());
    }

    public synchronized void addPlayer(ClientHandler player) {
        if (!players.contains(player)) {
            players.add(player);
            if (player.getNickname() != null) {
                scores.putIfAbsent(player.getNickname(), 0);
            }
        }
    }

    public synchronized void removePlayer(ClientHandler player) {
        int removedIdx = players.indexOf(player);
        if (removedIdx == -1) return;

        boolean wasDrawer = playing && roundActive && player.equals(currentDrawer);
        players.remove(removedIdx);

        // 앞쪽 참가자가 빠져도 다음 출제자를 건너뛰지 않도록 인덱스를 한 칸 되돌린다.
        if (removedIdx <= drawerIndex) {
            drawerIndex--;
        }

        if (!playing) {
            if (player.getNickname() != null) {
                scores.remove(player.getNickname());
            }
            return;
        }

        if (wasDrawer) {
            pendingDrawerLeft = true;
        }
    }

    // RoomManager가 참가자 목록과 공지를 보낸 뒤에 호출해 점수·라운드 메시지의 순서를 맞춘다.
    public synchronized void onPlayerLeftPostNotify() {
        // 인원 부족으로 인한 게임 종료를 출제자 퇴장 복구보다 우선한다.
        if (playing && players.size() < MIN_PLAYERS_TO_START) {
            pendingDrawerLeft = false;
            cancelGameDueToLackOfPlayers();
            return;
        }

        if (playing && pendingDrawerLeft) {
            pendingDrawerLeft = false;
            handleDrawerLeft();
            return;
        }

        broadcast(buildScoresMessage());

        // 미정답자가 나가면 남은 참가자만으로 정답 완료 조건을 다시 판단한다.
        if (playing && roundActive && areAllRemainingGuessersCorrect()) {
            finishRound("ALL_CORRECT");
        }
    }

    public boolean isEmpty() {
        return players.isEmpty();
    }

    public List<ClientHandler> getPlayers() {
        return new ArrayList<>(players);
    }

    public synchronized String startGame(ClientHandler requester) {
        if (playing) {
            return "ERROR|GAME_IN_PROGRESS";
        }
        if (!isHost(requester)) {
            return "ERROR|NOT_HOST";
        }
        if (players.size() < MIN_PLAYERS_TO_START) {
            return "ERROR|NOT_ENOUGH_PLAYERS";
        }

        cancelTimer();
        playing = true;
        currentRound = 0;
        drawerIndex = -1;
        pendingDrawerLeft = false;
        scores.clear();
        for (ClientHandler p : players) {
            if (p.getNickname() != null) {
                scores.put(p.getNickname(), 0);
            }
        }

        int totalRounds = getTotalRounds();
        broadcast("GAME_STARTED|" + totalRounds);
        broadcast(buildScoresMessage());
        startNextRound();
        return null;
    }

    private synchronized void startNextRound() {
        if (!playing) return;

        currentRound++;
        int totalRounds = getTotalRounds();
        if (currentRound > totalRounds) {
            completeGame();
            return;
        }

        int nextRoundId = currentRoundId + 1;
        prepareAndBeginRound(nextRoundId, currentRound);
    }

    private synchronized void prepareAndBeginRound(int roundId, int roundNumber) {
        cancelTimer();
        if (players.size() < MIN_PLAYERS_TO_START) {
            cancelGameDueToLackOfPlayers();
            return;
        }

        // 출제자 퇴장으로 라운드가 취소되면 이 시점의 점수로 복원한다.
        roundStartScores.clear();
        for (ClientHandler p : players) {
            String nick = p.getNickname();
            if (nick != null) {
                roundStartScores.put(nick, scores.getOrDefault(nick, 0));
            }
        }

        int roundDuration = getRoundDurationSeconds();
        currentRoundId = roundId;
        drawerIndex = (drawerIndex + 1) % players.size();
        currentDrawer = players.get(drawerIndex);
        currentWord = drawNextWord();
        remainingSeconds = roundDuration;
        roundActive = true;
        correctOrder.clear();
        correctNicknames.clear();

        String drawerName = currentDrawer.getNickname();
        broadcast("ROUND_START|" + roundId + "|" + roundNumber + "|" + drawerName + "|" + roundDuration);
        broadcast("CLEAR_NOTIFY|" + roundId);

        // 출제자에게만 제시어를 보내고 나머지 참가자에게는 글자 수만 알린다.
        for (ClientHandler p : players) {
            if (p.equals(currentDrawer)) {
                p.sendMessage("WORD|" + roundId + "|" + currentWord);
            } else {
                p.sendMessage("WORD_LENGTH|" + roundId + "|" + currentWord.length());
            }
        }

        broadcast("ROUND_TIME|" + roundId + "|" + remainingSeconds);
        startRoundTimer(roundId);
    }

    private String drawNextWord() {
        String drawn;
        if (gameMode == GameMode.THEME) {
            drawn = wordBank.drawWordByThemeCode(theme);
        } else {
            drawn = wordBank.drawWord();
        }

        if (drawn != null && !drawn.isBlank()) {
            return drawn;
        }
        return "무지개";
    }

    private void startRoundTimer(int roundId) {
        gameTimer = new Timer(true);
        gameTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                onTimerTick(roundId);
            }
        }, 1000L, 1000L);
    }

    private synchronized void onTimerTick(int roundId) {
        // 취소와 실행이 겹친 타이머가 새 라운드의 남은 시간을 줄이지 않도록 검사한다.
        if (!playing || !roundActive || currentRoundId != roundId) {
            return;
        }

        remainingSeconds--;
        if (remainingSeconds > 0) {
            broadcast("ROUND_TIME|" + roundId + "|" + remainingSeconds);
            if (remainingSeconds == getHintTriggerSeconds() && currentWord != null) {
                String initials = WordBank.extractInitials(currentWord);
                broadcastExcept(currentDrawer, "ROUND_HINT|" + roundId + "|" + initials);
            }
        } else {
            broadcast("ROUND_TIME|" + roundId + "|0");
            finishRound("TIMEOUT");
        }
    }

    // true이면 정답 처리 또는 정답 노출 방지가 끝났으므로 일반 채팅으로 전달하지 않는다.
    public synchronized boolean handleChatGuess(ClientHandler sender, String rawMessage) {
        if (!playing || !roundActive || currentWord == null || sender == null || sender.getNickname() == null) {
            return false;
        }

        String trimmedGuess = rawMessage.trim();
        if (!trimmedGuess.equals(currentWord)) {
            return false;
        }

        String nick = sender.getNickname();
        if (sender.equals(currentDrawer) || correctNicknames.contains(nick)) {
            return true;
        }

        correctNicknames.add(nick);
        correctOrder.add(nick);

        int rank = correctOrder.size();
        int guesserPoints = switch (rank) {
            case 1 -> 100;
            case 2 -> 80;
            case 3 -> 60;
            default -> 40;
        };
        int drawerBonus = 20;

        scores.merge(nick, guesserPoints, Integer::sum);
        if (currentDrawer != null && currentDrawer.getNickname() != null) {
            scores.merge(currentDrawer.getNickname(), drawerBonus, Integer::sum);
        }

        broadcast("CORRECT_NOTIFY|" + currentRoundId + "|" + nick + "|" + rank + "|" + guesserPoints);
        broadcast(buildScoresMessage());

        if (areAllRemainingGuessersCorrect()) {
            finishRound("ALL_CORRECT");
        }

        return true;
    }

    private boolean areAllRemainingGuessersCorrect() {
        int remainingGuessers = 0;
        for (ClientHandler p : players) {
            if (!p.equals(currentDrawer) && p.getNickname() != null) {
                remainingGuessers++;
                if (!correctNicknames.contains(p.getNickname())) {
                    return false;
                }
            }
        }
        return remainingGuessers > 0;
    }

    private synchronized void finishRound(String reason) {
        // 전원 정답과 시간 초과가 겹쳐도 종료 메시지와 후속 처리는 한 번만 실행한다.
        if (!roundActive) return;
        roundActive = false;
        cancelTimer();

        int finishedRoundId = currentRoundId;
        int finishedRoundNum = currentRound;
        int totalRounds = getTotalRounds();

        broadcast("ROUND_END|" + finishedRoundId + "|" + reason + "|" + currentWord);

        // 마지막 라운드는 정답 공개 직후 최종 순위를 보내고 카운트다운을 생략한다.
        if (finishedRoundNum >= totalRounds) {
            completeGame();
        } else {
            scheduleNextRound(finishedRoundId);
        }
    }

    private void scheduleNextRound(int finishedRoundId) {
        cancelTimer();
        gameTimer = new Timer(true);
        gameTimer.scheduleAtFixedRate(new TimerTask() {
            private int countdown = ROUND_TRANSITION_SECONDS;

            @Override
            public void run() {
                synchronized (Room.this) {
                    // 유효하지 않은 작업만 취소해 새 라운드가 사용하는 타이머에 영향을 주지 않는다.
                    if (!playing || currentRoundId != finishedRoundId || players.size() < MIN_PLAYERS_TO_START) {
                        this.cancel();
                        return;
                    }
                    if (countdown > 0) {
                        broadcast("ROUND_COUNTDOWN|" + finishedRoundId + "|" + countdown);
                        countdown--;
                    } else {
                        cancelTimer();
                        startNextRound();
                    }
                }
            }
        }, 0L, 1000L);
    }

    private synchronized void handleDrawerLeft() {
        roundActive = false;
        cancelTimer();

        scores.clear();
        for (ClientHandler p : players) {
            String nick = p.getNickname();
            if (nick != null) {
                scores.put(nick, roundStartScores.getOrDefault(nick, 0));
            }
        }

        int canceledRoundId = currentRoundId;
        int restartRoundId = currentRoundId + 1;
        int sameRoundNumber = currentRound;

        broadcast("ROUND_CANCEL|" + canceledRoundId + "|DRAWER_LEFT|" + ROUND_CANCEL_DELAY_SECONDS);
        broadcast(buildScoresMessage());

        gameTimer = new Timer(true);
        gameTimer.scheduleAtFixedRate(new TimerTask() {
            private int countdown = ROUND_CANCEL_DELAY_SECONDS;

            @Override
            public void run() {
                synchronized (Room.this) {
                    // 유효하지 않은 작업만 취소해 새 라운드가 사용하는 타이머에 영향을 주지 않는다.
                    if (!playing || currentRoundId != canceledRoundId || players.size() < MIN_PLAYERS_TO_START) {
                        this.cancel();
                        return;
                    }
                    if (countdown > 0) {
                        broadcast("ROUND_COUNTDOWN|" + canceledRoundId + "|" + countdown);
                        countdown--;
                    } else {
                        cancelTimer();
                        prepareAndBeginRound(restartRoundId, sameRoundNumber);
                    }
                }
            }
        }, 0L, 1000L);
    }

    private synchronized void cancelGameDueToLackOfPlayers() {
        roundActive = false;
        playing = false;
        currentDrawer = null;
        currentWord = null;
        cancelTimer();

        scores.clear();
        for (ClientHandler p : players) {
            String nick = p.getNickname();
            if (nick != null) {
                scores.put(nick, 0);
            }
        }

        broadcast(buildScoresMessage());
        broadcast("GAME_END|NOT_ENOUGH_PLAYERS");
    }

    private synchronized void completeGame() {
        roundActive = false;
        playing = false;
        currentDrawer = null;
        currentWord = null;
        cancelTimer();

        List<PlayerScore> ranking = new ArrayList<>();
        for (ClientHandler p : players) {
            String nick = p.getNickname();
            if (nick != null) {
                ranking.add(new PlayerScore(nick, scores.getOrDefault(nick, 0)));
            }
        }
        ranking.sort(Comparator.comparingInt(PlayerScore::score).reversed());

        StringBuilder sb = new StringBuilder("GAME_END|COMPLETED");
        int rank = 0;
        int prevScore = Integer.MIN_VALUE;
        for (int i = 0; i < ranking.size(); i++) {
            PlayerScore entry = ranking.get(i);
            if (entry.score() != prevScore) {
                rank = i + 1;
                prevScore = entry.score();
            }
            sb.append("|").append(entry.nickname())
              .append("|").append(entry.score())
              .append("|").append(rank);
        }

        broadcast(sb.toString());
    }

    private void cancelTimer() {
        if (gameTimer != null) {
            gameTimer.cancel();
            gameTimer.purge();
            gameTimer = null;
        }
    }

    public void broadcast(String message) {
        for (ClientHandler player : players) {
            player.sendMessage(message);
        }
    }

    public void broadcastExcept(ClientHandler excluded, String message) {
        for (ClientHandler player : players) {
            if (!player.equals(excluded)) {
                player.sendMessage(message);
            }
        }
    }

    public String buildPlayersMessage() {
        StringBuilder sb = new StringBuilder("PLAYERS");
        for (ClientHandler player : players) {
            if (player.getNickname() != null) {
                sb.append("|").append(player.getNickname());
            }
        }
        return sb.toString();
    }

    public String buildScoresMessage() {
        StringBuilder sb = new StringBuilder("SCORES");
        for (ClientHandler player : players) {
            String nick = player.getNickname();
            if (nick != null) {
                sb.append("|").append(nick).append("|").append(scores.getOrDefault(nick, 0));
            }
        }
        return sb.toString();
    }
}