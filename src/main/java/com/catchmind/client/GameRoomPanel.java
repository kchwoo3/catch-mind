package com.catchmind.client;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

public class GameRoomPanel extends JPanel {
	record FinalStanding(String nickname, int score, int rank) {}
	private record ScoreHighlight(int points, Timer timer) {}
	private final Map<String, ScoreHighlight> scoreHighlights = new HashMap<>();
	private final JTextArea chatHistory = new JTextArea();
	private final JButton startGameButton = new JButton("게임 시작");
	private final JButton leaveRoomButton = new JButton("방 나가기");
	private final JToggleButton muteButton = new JToggleButton("소리 켜짐");
	private GameAudio audio;
	private Runnable leaveRoomAction;
	private boolean leaveRoomPending;
	private final String localNickname;
	private final JTable playerTable;
	private final JLabel roundLabel;
	private final JLabel wordLabel;
	private final JLabel timeLabel;
	private final JProgressBar timeBar;
	private final DrawingPanel canvasPanel;
	private final JLabel canvasNoticeLabel = new JLabel();
	private final JLabel roundCountdownLabel = new JLabel("", JLabel.CENTER);
	private boolean roundTransitionActive;
	private int roundCountdownSeconds;
	private final Timer gameStartNoticeTimer =
	        new Timer(1500, event -> canvasNoticeLabel.setVisible(false));
	private final JPanel drawingTools;
	private boolean waitingForGame = true;
	private boolean startGamePending;
	private int totalRounds;
	private String currentDrawerNickname;
	private int currentRoundNumber;
	private int currentRoundId;
	private int wordLetterCount;
	private String lastRoundAnswer = "—";
	private Runnable startGameAction;
	private Function<String, CompletableFuture<Void>> chatSender = body -> {
	    System.out.println("CHAT|" + body);
	    return CompletableFuture.completedFuture(null);
	};

	void setChatSender(Function<String, CompletableFuture<Void>> chatSender) {
	    this.chatSender = chatSender;
	}

	public GameRoomPanel(String roomId, String localNickname) {
	    this(roomId, "라운드 —", 0, new Object[0][0], "", localNickname);
	    setDrawingAllowed(false);
	}

	private GameRoomPanel(String roomId, String roundText, int remainingSeconds,
	        Object[][] players, String chatText, String localNickname) {
	    super(new BorderLayout(14, 14));
	    gameStartNoticeTimer.setRepeats(false);
	    this.localNickname = localNickname;
		setBackground(new Color(0xDDF3FF));
		setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

		JPanel statusPanel = new JPanel(new GridLayout(1, 4, 12, 0));
		statusPanel.setBackground(new Color(0xBFE7FF));
		statusPanel.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));

		JLabel roomLabel = new JLabel("방 번호 " + roomId, JLabel.CENTER);
		roundLabel = new JLabel(roundText, JLabel.CENTER);
		wordLabel = new JLabel("제시어 —", JLabel.CENTER);

		for (JLabel label : new JLabel[] { roomLabel, roundLabel, wordLabel }) {
		    label.setFont(label.getFont().deriveFont(Font.BOLD, 16f));
		    label.setForeground(new Color(0x16366D));
		    canvasNoticeLabel.setOpaque(true);
		    canvasNoticeLabel.setBackground(Color.WHITE);
		    canvasNoticeLabel.setBorder(BorderFactory.createCompoundBorder(
		            BorderFactory.createLineBorder(new Color(0xBFE7FF)),
		            BorderFactory.createEmptyBorder(12, 18, 12, 18)));
		    statusPanel.add(label);
		}

		String timeText = remainingSeconds == 0
		        ? "남은 시간 —"
		        : "남은 시간 " + remainingSeconds + "초";

		timeLabel = new JLabel(timeText, JLabel.CENTER);
		timeLabel.setFont(timeLabel.getFont().deriveFont(Font.BOLD, 14f));
		timeLabel.setForeground(new Color(0x16366D));

		timeBar = new JProgressBar();
		timeBar.setValue(remainingSeconds);

		JPanel timerPanel = new JPanel(new BorderLayout(0, 4));
		timerPanel.setOpaque(false);
		timerPanel.add(timeLabel, BorderLayout.NORTH);
		timerPanel.add(timeBar, BorderLayout.CENTER);

		statusPanel.add(timerPanel);

		add(statusPanel, BorderLayout.NORTH);

		canvasPanel = new DrawingPanel();
		canvasPanel.setBorder(BorderFactory.createLineBorder(Color.LIGHT_GRAY));
		canvasPanel.setLayout(new GridBagLayout());
		canvasNoticeLabel.setFont(canvasNoticeLabel.getFont().deriveFont(Font.BOLD, 18f));
		canvasNoticeLabel.setForeground(new Color(0x16366D));
		canvasNoticeLabel.setVisible(false);
		roundCountdownLabel.setFont(roundCountdownLabel.getFont().deriveFont(Font.BOLD, 30f));
		roundCountdownLabel.setForeground(new Color(0x16366D));
		roundCountdownLabel.setVisible(false);

		JPanel noticePanel = new JPanel(new BorderLayout(0, 6));
		noticePanel.setOpaque(false);
		noticePanel.add(canvasNoticeLabel, BorderLayout.CENTER);
		noticePanel.add(roundCountdownLabel, BorderLayout.SOUTH);
		canvasPanel.add(noticePanel);

		drawingTools = canvasPanel.createToolsPanel();
		drawingTools.setOpaque(false);

		JPanel drawingArea = new JPanel(new BorderLayout());
		drawingArea.setOpaque(false);
		drawingArea.add(canvasPanel, BorderLayout.CENTER);
		drawingArea.add(drawingTools, BorderLayout.SOUTH);

		add(drawingArea, BorderLayout.CENTER);

		String[] columns = { "닉네임", "점수", "역할" };
		playerTable = new JTable(new DefaultTableModel(players, columns));
		
		DefaultTableCellRenderer nicknameRenderer = new DefaultTableCellRenderer();
		playerTable.getColumnModel().getColumn(0).setCellRenderer(
		        (table, value, selected, focused, row, column) ->
		                nicknameRenderer.getTableCellRendererComponent(
		                        table, localNickname.equals(value) ? value + " (나)" : value,
		                        selected, focused, row, column));
		
		DefaultTableCellRenderer scoreRenderer = new DefaultTableCellRenderer();
		DefaultTableCellRenderer highlightRenderer = new DefaultTableCellRenderer();
		highlightRenderer.setBackground(new Color(0xFFF0B3));
		highlightRenderer.setForeground(new Color(0x5A3C00));

		playerTable.getColumnModel().getColumn(1).setCellRenderer(
		        (table, value, selected, focused, row, column) -> {
		            int modelRow = table.convertRowIndexToModel(row);
		            String nickname = (String) table.getModel().getValueAt(modelRow, 0);
		            ScoreHighlight highlight = scoreHighlights.get(nickname);

		            if (highlight == null) {
		                return scoreRenderer.getTableCellRendererComponent(
		                        table, value, selected, focused, row, column);
		            }

		            String scoreText = value + " (+" + highlight.points() + ")";
		            return highlightRenderer.getTableCellRendererComponent(
		                    table, scoreText, selected, focused, row, column);
		        });

		if (playerTable.getRowCount() > 0) {
		    playerTable.setValueAt("방장", 0, 2);
		}
		playerTable.setDefaultEditor(Object.class, null);
		playerTable.setRowHeight(24);
		playerTable.setFillsViewportHeight(true);

		JPanel playersPanel = new JPanel(new BorderLayout());
		playersPanel.setBackground(Color.WHITE);
		playersPanel.setBorder(BorderFactory.createTitledBorder("참가자 목록"));
		playersPanel.add(new JScrollPane(playerTable), BorderLayout.CENTER);
		startGameButton.addActionListener(event -> startGameAction.run());
		playersPanel.add(startGameButton, BorderLayout.SOUTH);
		updateStartButton();
		playersPanel.setPreferredSize(new Dimension(260, 160));

		JPanel sidePanel = new JPanel(new BorderLayout(0, 10));
		sidePanel.setPreferredSize(new Dimension(260, 0));
		sidePanel.setOpaque(false);
		sidePanel.add(playersPanel, BorderLayout.NORTH);

		chatHistory.setText(chatText);
		chatHistory.setEditable(false);
		chatHistory.setLineWrap(true);
		chatHistory.setWrapStyleWord(true);

		JPanel chatInputPanel = new JPanel(new BorderLayout(4, 0));
		chatInputPanel.setOpaque(false);
		JTextField chatInput = new JTextField();
		JButton chatSendButton = new JButton("전송");

		JLabel chatError = new JLabel("전송 실패. 연결을 확인하세요.");
		chatError.setForeground(new Color(0xA32121));
		chatError.setVisible(false);
		chatInputPanel.add(chatError, BorderLayout.SOUTH);

		ActionListener sendChat = event -> {
		    String body = chatInput.getText().strip();
		    if (leaveRoomPending || body.isEmpty() || !chatSendButton.isEnabled()) {
		        return;
		    }

		    chatError.setVisible(false);
		    chatSendButton.setEnabled(false);
		    chatInput.setEditable(false);

		    chatSender.apply(body).whenComplete((result, error) -> {
		        SwingUtilities.invokeLater(() -> {
		            if (error == null) {
		                chatInput.setText("");
		            } else {
		                chatError.setVisible(true);
		            }

		            chatSendButton.setEnabled(true);
		            chatInput.setEditable(true);
		            chatInput.requestFocusInWindow();
		        });
		    });
		};

		chatInput.addActionListener(sendChat);
		chatSendButton.addActionListener(sendChat);

		chatInputPanel.add(chatInput, BorderLayout.CENTER);
		chatInputPanel.add(chatSendButton, BorderLayout.EAST);

		JPanel chatPanel = new JPanel(new BorderLayout(0, 4));
		chatPanel.setBackground(Color.WHITE);
		chatPanel.setBorder(BorderFactory.createTitledBorder("채팅"));
		chatPanel.add(new JScrollPane(chatHistory), BorderLayout.CENTER);
		chatPanel.add(chatInputPanel, BorderLayout.SOUTH);

		sidePanel.add(chatPanel, BorderLayout.CENTER);
		leaveRoomButton.setEnabled(false);
		leaveRoomButton.addActionListener(event -> requestLeaveRoom());
		muteButton.setEnabled(false);

		JPanel roomButtons = new JPanel(new GridLayout(1, 2, 6, 0));
		roomButtons.setOpaque(false);
		roomButtons.add(muteButton);
		roomButtons.add(leaveRoomButton);
		sidePanel.add(roomButtons, BorderLayout.SOUTH);

		add(sidePanel, BorderLayout.EAST);
	}
	
	void updatePlayers(String[] nicknames) {
		List<String> activeNicknames = Arrays.asList(nicknames);
		scoreHighlights.entrySet().removeIf(entry -> {
		    if (activeNicknames.contains(entry.getKey())) {
		        return false;
		    }
		    entry.getValue().timer().stop();
		    return true;
		});
	    Map<String, Integer> currentScores = new HashMap<>();

	    for (int row = 0; row < playerTable.getRowCount(); row++) {
	        String nickname = (String) playerTable.getValueAt(row, 0);
	        int score = (Integer) playerTable.getValueAt(row, 1);
	        currentScores.put(nickname, score);
	    }

	    DefaultTableModel playerModel = (DefaultTableModel) playerTable.getModel();
	    playerModel.setRowCount(0);

	    for (String nickname : nicknames) {
	        playerModel.addRow(new Object[] {
	            nickname, currentScores.getOrDefault(nickname, 0), ""
	        });
	    }

	    updatePlayerRoles();
	    updateStartButton();
	}
	
	void setLeaveRoomAction(Runnable action) {
	    leaveRoomAction = action;
	    leaveRoomButton.setEnabled(action != null && !leaveRoomPending);
	}

	private void requestLeaveRoom() {
	    if (leaveRoomAction == null || leaveRoomPending) {
	        return;
	    }

	    if (isGameInProgress()) {
	        int result = JOptionPane.showConfirmDialog(this,
	                "게임이 진행 중입니다. 방에서 나갈까요?",
	                "방 나가기", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);

	        if (result != JOptionPane.YES_OPTION) {
	            return;
	        }
	    }

	    setLeaveRoomPending(true);
	    leaveRoomAction.run();
	}

	boolean isLeaveRoomPending() {
	    return leaveRoomPending;
	}

	void showLeaveRoomFailure(String message) {
	    if (leaveRoomPending) {
	        setLeaveRoomPending(false);
	        appendSystemMessage(message);
	    }
	}

	private void setLeaveRoomPending(boolean pending) {
	    leaveRoomPending = pending;
	    leaveRoomButton.setEnabled(leaveRoomAction != null && !pending);
	    updateStartButton();
	    setDrawingAllowed(localNickname.equals(currentDrawerNickname));
	}
	
	void setStartGameAction(Runnable startGameAction) {
	    this.startGameAction = startGameAction;
	    updateStartButton();
	}

	void setGameAudio(GameAudio audio) {
	    this.audio = audio;
	    audio.bindMuteButton(muteButton);
	}

	void setWaitingForGame(boolean waitingForGame) {
	    boolean changed = this.waitingForGame != waitingForGame;
	    this.waitingForGame = waitingForGame;
	    updateStartButton();

	    if (changed && audio != null) {
	        if (waitingForGame) {
	            audio.playLobbyMusic();
	        } else {
	            audio.playGameMusic();
	        }
	        audio.playNotice();
	    }
	}
	
	void setStartGamePending(boolean startGamePending) {
	    this.startGamePending = startGamePending;
	    updateStartButton();
	}

	void handleGameStarted(int totalRounds) {
	    this.totalRounds = totalRounds;
	    startGamePending = false;
	    setWaitingForGame(false);
	    roundLabel.setText("라운드 — / " + this.totalRounds);
	    appendSystemMessage("게임이 시작되었습니다.");
	}

	void showStartGameFailure(String message) {
	    if (!startGamePending) {
	        return;
	    }

	    setStartGamePending(false);
	    appendSystemMessage(message);
	}

	private void updateStartButton() {
	    boolean canStart = waitingForGame
	            && !startGamePending
	            && !leaveRoomPending
	            && startGameAction != null
	            && playerTable.getRowCount() >= 3
	            && localNickname.equals(playerTable.getValueAt(0, 0));

	    startGameButton.setEnabled(canStart);
	}
	
	private void setDrawingAllowed(boolean allowed) {
		allowed = allowed && !leaveRoomPending;
	    canvasPanel.setDrawingAllowed(allowed);

	    for (Component tool : drawingTools.getComponents()) {
	        tool.setEnabled(allowed);
	    }
	}
	
	void setDrawingSender(Consumer<String> sendCommand) {
	    canvasPanel.setDrawingActions(segment -> {
	        String color = String.format("#%06X", segment.color().getRGB() & 0xFFFFFF);
	        sendCommand.accept("DRAW|" + currentRoundId
	                + "|" + segment.from().x + "|" + segment.from().y
	                + "|" + segment.to().x + "|" + segment.to().y
	                + "|" + color + "|" + segment.width());
	    }, () -> sendCommand.accept("CLEAR|" + currentRoundId));
	}

	void showDrawingSegment(int x1, int y1, int x2, int y2, Color color, int width) {
	    canvasPanel.addSegment(new DrawingPanel.Segment(
	            new Point(x1, y1), new Point(x2, y2), color, width));
	}

	void showDrawingCleared() {
	    canvasPanel.clearSegments();
	}
	
	void handleRoundStart(int roundId, int roundNumber, String drawerNickname, int roundSeconds) {
	    if (waitingForGame || roundId <= currentRoundId || roundNumber < 1
	            || roundNumber > totalRounds || drawerNickname.isBlank() || roundSeconds <= 0) {
	        return;
	    }

	    currentRoundId = roundId;
	    startRound(roundNumber, totalRounds, drawerNickname, roundSeconds);
	}

	boolean isCurrentRound(int roundId) {
	    return !waitingForGame && currentDrawerNickname != null && currentRoundId == roundId;
	}
	
	void startRound(int roundNumber, int totalRounds, String drawerNickname, int roundSeconds) {
		clearScoreHighlights();
		clearRoundCountdown();
		wordLetterCount = 0;
	    boolean firstRound = currentRoundNumber == 0 && roundNumber == 1;
	    gameStartNoticeTimer.stop();

	    setWaitingForGame(false);
	    currentRoundNumber = roundNumber;
	    lastRoundAnswer = "—";
	    currentDrawerNickname = drawerNickname;
	    canvasNoticeLabel.setVisible(false);
	    canvasPanel.clearDrawing();
	    setDrawingAllowed(localNickname.equals(currentDrawerNickname));
	    wordLabel.setText("제시어 —");
	    roundLabel.setText("라운드 " + roundNumber + " / " + totalRounds);
	    timeBar.setMaximum(roundSeconds);
	    updateRemainingTime(roundSeconds);
	    updatePlayerRoles();

	    if (firstRound) {
	        canvasNoticeLabel.setText("게임이 시작되었습니다!");
	        canvasNoticeLabel.setVisible(true);
	        gameStartNoticeTimer.restart();
	    }
	}

	boolean isGameInProgress() {
	    return !waitingForGame;
	}

	void handleRoundEnd(String reason, String answer) {
	    int transitionSeconds = currentRoundNumber == totalRounds ? 0 : 3;
	    showRoundEnd(answer, transitionSeconds, "TIMEOUT".equals(reason));
	}

	void handleGameCompleted(List<FinalStanding> standings) {
	    showGameCompleted(standings, lastRoundAnswer);
	}
	
	private void showRoundEnd(String answer, int transitionSeconds, boolean timedOut) {
	    clearRoundCountdown();
	    roundTransitionActive = transitionSeconds > 0;
	    wordLetterCount = 0;
		gameStartNoticeTimer.stop();
		lastRoundAnswer = answer;
	    currentDrawerNickname = null;
	    setDrawingAllowed(false);
	    updatePlayerRoles();
	    wordLabel.setText("정답 " + answer);
	    timeLabel.setText(timedOut ? "시간 초과" : "라운드 종료");

	    String notice = "라운드가 종료됐습니다.";

	    if (timedOut) {
	        notice = "시간이 초과됐습니다. 정답은 " + answer + "입니다.";
	        appendSystemMessage(notice);

	        if (transitionSeconds > 0) {
	            String escapedNotice = notice.replace("&", "&amp;")
	                    .replace("<", "&lt;")
	                    .replace(">", "&gt;");

	            notice = "<html><center>" + escapedNotice + "<br>"
	                    + transitionSeconds + "초 후 다음 라운드가 시작됩니다."
	                    + "</center></html>";
	        }
	    } else if (transitionSeconds > 0) {
	        notice += " " + transitionSeconds + "초 후 다음 라운드가 시작됩니다.";
	    }

	    canvasNoticeLabel.setText(notice);
	    canvasNoticeLabel.setVisible(true);
	    if (timedOut && transitionSeconds > 0 && audio != null) {
	        audio.playNotice();
	    }
	}
	
	void handleRoundCountdown(int roundId, int seconds) {
	    if (roundId == currentRoundId) {
	        showRoundCountdown(seconds);
	    }
	}
	
	void showRoundCountdown(int seconds) {
	    if (!roundTransitionActive || seconds < 1 || seconds > 3) {
	        return;
	    }

	    roundCountdownSeconds = seconds;
	    roundCountdownLabel.setText(Integer.toString(seconds));
	    roundCountdownLabel.setVisible(true);
	}

	private void clearRoundCountdown() {
	    roundTransitionActive = false;
	    roundCountdownSeconds = 0;
	    roundCountdownLabel.setText("");
	    roundCountdownLabel.setVisible(false);
	}

	private void updatePlayerRoles() {
	    for (int row = 0; row < playerTable.getRowCount(); row++) {
	        boolean isHost = row == 0;
	        boolean isDrawer = currentDrawerNickname != null
	                && currentDrawerNickname.equals(playerTable.getValueAt(row, 0));
	        String role = isHost ? "방장" : "";

	        if (isDrawer) {
	            role = isHost ? "방장 · 출제자" : "출제자";
	        }

	        playerTable.setValueAt(role, row, 2);
	    }
	}
	
	void showRoundCancelled(int transitionSeconds) {
		clearScoreHighlights();
		clearRoundCountdown();
		roundTransitionActive = transitionSeconds > 0;
		wordLetterCount = 0;
		gameStartNoticeTimer.stop();
	    currentDrawerNickname = null;
	    setDrawingAllowed(false);
	    updatePlayerRoles();
	    canvasPanel.clearDrawing();
	    wordLabel.setText("제시어 —");
	    timeLabel.setText("라운드 취소");
	    timeBar.setValue(0);
	    canvasNoticeLabel.setText("출제자가 퇴장했습니다. " + transitionSeconds
	            + "초 후 다음 출제자로 넘어갑니다.");
	    canvasNoticeLabel.setVisible(true);
	    if (audio != null) {
	        audio.playNotice();
	    }
	}
	
	void showWord(String word) {
	    if (localNickname.equals(currentDrawerNickname)) {
	        wordLabel.setText("제시어 " + word);
	    }
	}

	void showWordLength(int letterCount) {
	    if (currentDrawerNickname != null && !localNickname.equals(currentDrawerNickname)
	            && letterCount > 0) {
	        wordLetterCount = letterCount;
	        wordLabel.setText("제시어 " + wordLetterCount + "글자");
	    }
	}

	void showWordHint(String hint) {
	    if (currentDrawerNickname == null || localNickname.equals(currentDrawerNickname)
	            || wordLetterCount <= 0 || hint == null || hint.isBlank()) {
	        return;
	    }

	    wordLabel.setText("제시어 " + wordLetterCount + "글자 · 초성 " + hint);
	}
	
	void updateRemainingTime(int remainingSeconds) {
	    timeBar.setValue(remainingSeconds);
	    timeLabel.setText("남은 시간 " + timeBar.getValue() + "초");
	}
	
	void showCorrectAnswer(String nickname, int rank, int earnedPoints) {
		if (audio != null) {
		    audio.playCorrect();
		}
	    appendSystemMessage(nickname + "님이 " + rank + "번째로 정답을 맞혔습니다. (+"
	            + earnedPoints + "점)");

	    ScoreHighlight previous = scoreHighlights.remove(nickname);
	    if (previous != null) {
	        previous.timer().stop();
	    }

	    Timer timer = new Timer(1500, event -> {
	        scoreHighlights.remove(nickname);
	        playerTable.repaint();
	    });
	    timer.setRepeats(false);

	    scoreHighlights.put(nickname, new ScoreHighlight(earnedPoints, timer));
	    timer.start();
	    playerTable.repaint();
	}

	private void clearScoreHighlights() {
	    for (ScoreHighlight highlight : scoreHighlights.values()) {
	        highlight.timer().stop();
	    }
	    scoreHighlights.clear();
	    playerTable.repaint();
	}

	@Override
	public void removeNotify() {
	    clearScoreHighlights();
	    super.removeNotify();
	}

	void updateScores(Map<String, Integer> scores) {
	    for (int row = 0; row < playerTable.getRowCount(); row++) {
	        String nickname = (String) playerTable.getValueAt(row, 0);
	        playerTable.setValueAt(scores.getOrDefault(nickname, 0), row, 1);
	    }
	}
	
	void showGameCompleted(List<FinalStanding> standings, String lastAnswer) {
	    Map<String, Integer> finalScores = new HashMap<>();
	    Map<Integer, Integer> rankCounts = new HashMap<>();

	    for (FinalStanding standing : standings) {
	        finalScores.put(standing.nickname(), standing.score());
	        rankCounts.merge(standing.rank(), 1, Integer::sum);
	    }

	    StringBuilder message = new StringBuilder("마지막 제시어 ")
	            .append(lastAnswer).append("\n\n");

	    for (FinalStanding standing : standings) {
	        if (rankCounts.get(standing.rank()) > 1) {
	            message.append("공동 ");
	        }

	        message.append(standing.rank()).append("위  ")
	                .append(standing.nickname()).append("  ")
	                .append(standing.score()).append("점\n");
	    }

	    updateScores(finalScores);
	    returnToWaiting();
	    showGameEndNotice(message.toString(), "최종 결과", JOptionPane.INFORMATION_MESSAGE);
	}
	
	void showGameAbortedForTooFewPlayers() {
	    updateScores(Map.of());
	    canvasPanel.clearDrawing();
	    returnToWaiting();

	    showGameEndNotice("참가자가 2명 이하가 되어 이번 게임을 종료합니다.",
	            "게임 종료", JOptionPane.WARNING_MESSAGE);
	}

	private void showGameEndNotice(String message, String title, int messageType) {
	    if (leaveRoomPending) {
	        appendSystemMessage(title + "\n" + message.stripTrailing());
	        return;
	    }

	    JOptionPane.showMessageDialog(this, message, title, messageType);
	}

	private void returnToWaiting() {
		clearScoreHighlights();
		clearRoundCountdown();
		wordLetterCount = 0;
		gameStartNoticeTimer.stop();
	    currentRoundNumber = 0;
	    currentDrawerNickname = null;
	    canvasNoticeLabel.setVisible(false);
	    wordLabel.setText("제시어 —");
	    roundLabel.setText("라운드 —");
	    timeLabel.setText("남은 시간 —");
	    timeBar.setValue(0);
	    setDrawingAllowed(false);
	    updatePlayerRoles();
	    setWaitingForGame(true);
	}
	
	void appendChatMessage(String nickname, String body) {
		appendChatLine(nickname + ": " + body);
	}

	void appendSystemMessage(String body) {
		appendChatLine("[시스템] " + body);
	}

	private void appendChatLine(String line) {
		if (chatHistory.getDocument().getLength() > 0) {
			chatHistory.append("\n");
		}

		chatHistory.append(line);
		chatHistory.setCaretPosition(chatHistory.getDocument().getLength());
	}
	
	private List<FinalStanding> buildPreviewStandings() {
	    List<FinalStanding> orderedScores = new ArrayList<>();

	    for (int row = 0; row < playerTable.getRowCount(); row++) {
	        String nickname = (String) playerTable.getValueAt(row, 0);
	        int score = (Integer) playerTable.getValueAt(row, 1);
	        orderedScores.add(new FinalStanding(nickname, score, 0));
	    }

	    orderedScores.sort(Comparator.comparingInt(FinalStanding::score).reversed());

	    List<FinalStanding> standings = new ArrayList<>();
	    int rank = 1;

	    for (int index = 0; index < orderedScores.size(); index++) {
	        FinalStanding player = orderedScores.get(index);
	        if (index > 0 && player.score() != orderedScores.get(index - 1).score()) {
	            rank = index + 1;
	        }
	        standings.add(new FinalStanding(player.nickname(), player.score(), rank));
	    }

	    return standings;
	}

	public static void main(String[] args) {
		SwingUtilities.invokeLater(() -> {
			JFrame frame = new JFrame("낙서한판 - 게임방 미리보기");
			frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
			Object[][] samplePlayers = {
				    { "그림왕", 0 },
				    { "스케치왕", 0 },
				    { "그림친구", 0 },
				    { "낙서왕", 0 }
				};
				String sampleChat = "그림왕: 안녕하세요!\n스케치왕: 반가워요!";

				String[] roleOptions = { "방장", "일반 참가자" };
				int selectedRole = JOptionPane.showOptionDialog(
				        null, "미리보기에서 확인할 역할을 선택하세요.", "게임방 미리보기",
				        JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
				        null, roleOptions, roleOptions[0]);

				if (selectedRole == JOptionPane.CLOSED_OPTION) {
				    frame.dispose();
				    return;
				}

				String previewNickname = selectedRole == 0 ? "그림왕" : "그림친구";
				GameRoomPanel previewRoom =
				        new GameRoomPanel("1", "라운드 —", 0, samplePlayers, sampleChat, previewNickname);
				GameAudio previewAudio = new GameAudio();
				previewRoom.setGameAudio(previewAudio);
				previewAudio.playLobbyMusic();
				previewRoom.setDrawingAllowed(false);
				
				int totalRounds = 12;
				int roundSeconds = 140;
				List<String> previewWords = List.of(
				        "해바라기", "소방차", "아이스크림", "자전거", "비행기", "강아지", "무지개",
				        "눈사람", "우산", "카메라", "냉장고", "붕어빵", "시계");

				String hintPreviewWord = "사과";
				
				JButton previewAbortButton = new JButton("인원 부족 종료 미리보기");
				previewAbortButton.setEnabled(false);

				Timer previewTransitionTimer = new Timer(1000, null);

				Timer previewTimer = new Timer(1000, event -> {
				    Timer countdown = (Timer) event.getSource();
				    int roundNumber = previewRoom.currentRoundNumber;
				    int remainingSeconds = previewRoom.timeBar.getValue() - 1;
				    previewRoom.updateRemainingTime(remainingSeconds);
				    
				    if (remainingSeconds == 40 && hintPreviewWord.equals(event.getActionCommand())) {
				        previewRoom.showWordHint("ㅅㄱ");
				    }

				    boolean allCorrect = roundNumber == 1 && remainingSeconds == 131;

				    if (roundNumber == 1) {
				        if (remainingSeconds == 137) {
				            previewRoom.showCorrectAnswer("스케치왕", 1, 100);
				            previewRoom.updateScores(Map.of("그림왕", 20, "스케치왕", 100));
				        } else if (remainingSeconds == 134) {
				            previewRoom.showCorrectAnswer("그림친구", 2, 80);
				            previewRoom.updateScores(Map.of("그림왕", 40, "스케치왕", 100, "그림친구", 80));
				        } else if (allCorrect) {
				            previewRoom.showCorrectAnswer("낙서왕", 3, 60);
				            previewRoom.updateScores(Map.of("그림왕", 60, "스케치왕", 100, "그림친구", 80, "낙서왕", 60));
				        }
				    } else if (roundNumber == 2 && "스케치왕".equals(previewRoom.currentDrawerNickname)) {
				        if (remainingSeconds == 137) {
				            previewRoom.showCorrectAnswer("그림왕", 1, 100);
				            previewRoom.updateScores(Map.of("그림왕", 160, "스케치왕", 120, "그림친구", 80, "낙서왕", 60));
				        } else if (remainingSeconds == 134) {
				            countdown.stop();
				            DefaultTableModel playerModel = (DefaultTableModel) previewRoom.playerTable.getModel();
				            playerModel.removeRow(1);

				            previewRoom.showRoundCancelled(3);
				            previewRoom.updateScores(Map.of("그림왕", 60, "그림친구", 80, "낙서왕", 60));
				            previewTransitionTimer.setActionCommand("retry");
				            previewRoom.showRoundCountdown(3);
				            previewTransitionTimer.restart();
				            return;
				        }
				    }

				    if (remainingSeconds <= 0 || allCorrect) {
				        countdown.stop();
				        String answer = event.getActionCommand();

				        if (roundNumber == totalRounds) {
				            previewAbortButton.setEnabled(false);
				            previewRoom.showRoundEnd(answer, 0, !allCorrect);
				            previewRoom.showGameCompleted(previewRoom.buildPreviewStandings(), answer);
				        } else {
				        	previewRoom.showRoundEnd(answer, 3, !allCorrect);
				            previewTransitionTimer.setActionCommand("next");
				            previewRoom.showRoundCountdown(3);
				            previewTransitionTimer.restart();
				        }
				    }
				});

				previewTransitionTimer.addActionListener(event -> {
					if (previewRoom.roundCountdownSeconds == 0) {
					    previewTransitionTimer.stop();
					    return;
					}

					if (previewRoom.roundCountdownSeconds > 1) {
					    previewRoom.showRoundCountdown(previewRoom.roundCountdownSeconds - 1);
					    return;
					}

					previewTransitionTimer.stop();
				    boolean retry = "retry".equals(event.getActionCommand());
				    int nextRound = previewRoom.currentRoundNumber + (retry ? 0 : 1);
				    int playerCount = previewRoom.playerTable.getRowCount();
				    int drawerRow = (nextRound - 1) % playerCount;
				    String drawer = (String) previewRoom.playerTable.getValueAt(drawerRow, 0);

				    int wordIndex = nextRound - 1;
				    if (playerCount < samplePlayers.length) {
				        wordIndex++;
				    }
				    String word = previewWords.get(wordIndex);

				    previewRoom.startRound(nextRound, totalRounds, drawer, roundSeconds);
				    if (previewNickname.equals(drawer)) {
				        previewRoom.showWord(word);
				    } else {
				        previewRoom.showWordLength(word.length());
				    }

				    previewTimer.setActionCommand(word);
				    previewTimer.restart();
				});

				frame.addWindowListener(new WindowAdapter() {
				    @Override
				    public void windowClosed(WindowEvent event) {
				    	previewAudio.close();
				        previewTimer.stop();
				        previewTransitionTimer.stop();
				    }
				});

				previewRoom.setStartGameAction(() -> {
				    previewAbortButton.setEnabled(true);
				    previewRoom.updateScores(Map.of());

				    String firstWord = previewWords.get(0);
				    previewRoom.startRound(1, totalRounds, "그림왕", roundSeconds);
				    previewRoom.showWord(firstWord);
				    previewTimer.setActionCommand(firstWord);
				    previewTimer.restart();
				});
				
			previewRoom.appendSystemMessage("그림친구님이 입장했습니다.");
			previewRoom.setChatSender(body -> {
				previewRoom.appendChatMessage(previewNickname, body);
			    return CompletableFuture.completedFuture(null);
			});

			JButton previewFinishButton = new JButton("12라운드 완료 미리보기");
			previewFinishButton.addActionListener(event -> {
				previewAbortButton.setEnabled(false);
			    previewTimer.stop();
			    previewTransitionTimer.stop();

			    DefaultTableModel playerModel = (DefaultTableModel) previewRoom.playerTable.getModel();
			    playerModel.setRowCount(0);
			    for (Object[] player : samplePlayers) {
			        playerModel.addRow(player);
			    }

			    previewRoom.startRound(12, 12, "그림왕", 140);
			    previewRoom.showRoundEnd("아이스크림", 0, false);
			    previewRoom.showGameCompleted(List.of(
			            new FinalStanding("그림왕", 720, 1),
			            new FinalStanding("스케치왕", 720, 1),
			            new FinalStanding("그림친구", 500, 3),
			            new FinalStanding("낙서왕", 500, 3)), "아이스크림");
			});

			previewAbortButton.addActionListener(event -> {
			    previewTimer.stop();
			    previewTransitionTimer.stop();
			    previewAbortButton.setEnabled(false);

			    DefaultTableModel playerModel =
			            (DefaultTableModel) previewRoom.playerTable.getModel();
			    playerModel.setRowCount(2);

			    previewRoom.showGameAbortedForTooFewPlayers();
			});

			JButton previewHintButton = new JButton("초성 힌트 미리보기");
			previewHintButton.addActionListener(event -> {
			    previewTimer.stop();
			    previewTransitionTimer.stop();
			    previewAbortButton.setEnabled(true);

			    String hintDrawer = "그림왕";
			    previewRoom.startRound(3, totalRounds, hintDrawer, 45);

			    if (previewNickname.equals(hintDrawer)) {
			        previewRoom.showWord(hintPreviewWord);
			    } else {
			        previewRoom.showWordLength(hintPreviewWord.length());
			    }

			    previewTimer.setActionCommand(hintPreviewWord);
			    previewTimer.restart();
			});
			
			JPanel previewControls = new JPanel();
			previewControls.add(previewFinishButton);
			previewControls.add(previewAbortButton);
			previewControls.add(previewHintButton);

			JPanel previewContent = new JPanel(new BorderLayout());
			previewContent.add(previewRoom, BorderLayout.CENTER);
			previewContent.add(previewControls, BorderLayout.SOUTH);
			frame.setContentPane(previewContent);
			frame.setSize(1080, 660);
			frame.setLocationRelativeTo(null);
			frame.setVisible(true);
		});
	}
}