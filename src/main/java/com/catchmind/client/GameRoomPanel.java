package com.catchmind.client;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.net.URL;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicProgressBarUI;
import javax.swing.plaf.basic.BasicToggleButtonUI;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

public class GameRoomPanel extends JPanel {
	record FinalStanding(String nickname, int score, int rank) {}
	private record ScoreHighlight(int points, Timer timer) {}
	private final Map<String, ScoreHighlight> scoreHighlights = new HashMap<>();
	private final RoomChatPane chatHistory = new RoomChatPane();
	private final JButton startGameButton = new JButton("게임 시작");
	private final JButton leaveRoomButton = new JButton("방 나가기");
	private final JToggleButton muteButton = new JToggleButton("소리 켜짐");
	private GameAudio audio;
	private Runnable leaveRoomAction;
	private boolean leaveRoomPending;
	private final String localNickname;
	private final JLabel roomModeLabel = new JLabel("기본전");
	private final JTable playerTable;
	private final JLabel roundLabel;
	private final JLabel wordLabel;
	private final JToggleButton referenceButton = new JToggleButton("참고 사진 보기");
	private BufferedImage roundReferenceImage;
	private final JLabel timeLabel;
	private final JProgressBar timeBar;
	private final DrawingPanel canvasPanel;
	private final JLabel canvasNoticeLabel = new JLabel("", JLabel.CENTER);
	private final JLabel canvasNoticeDetailLabel = new JLabel("", JLabel.CENTER);
	private final JLabel roundCountdownLabel = new JLabel("", JLabel.CENTER);
	private final JPanel canvasNoticeCard;
	private boolean roundTransitionActive;
	private final Timer gameStartNoticeTimer =
			new Timer(1500, event -> hideCanvasNotice());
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
	private Function<String, CompletableFuture<Void>> chatSender;

	void setChatSender(Function<String, CompletableFuture<Void>> chatSender) {
	    this.chatSender = chatSender;
	}

	public GameRoomPanel(String roomId, String localNickname) {
	    super(new BorderLayout(10, 10));
	    gameStartNoticeTimer.setRepeats(false);
	    this.localNickname = localNickname;
	    setBackground(new Color(0xE7F5FF));
		setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

		JLabel roomValue = new JLabel(roomId);
		roundLabel = new JLabel("—");
		wordLabel = new JLabel("—");
		timeLabel = new JLabel("—");

		timeBar = new JProgressBar();
		timeBar.setUI(new BasicProgressBarUI());
		timeBar.setBorderPainted(false);
		timeBar.setPreferredSize(new Dimension(0, 5));
		timeBar.setBackground(new Color(0xE1EDF8));
		timeBar.setForeground(new Color(0x2A84CF));
		timeBar.setValue(0);

		JPanel timerCell = createStatusCell("남은 시간", timeLabel, 132);
		timerCell.add(timeBar, BorderLayout.SOUTH);

		JPanel statusPanel = new JPanel(new GridBagLayout());
		statusPanel.setBackground(Color.WHITE);
		statusPanel.setBorder(BorderFactory.createCompoundBorder(
		        BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true),
		        BorderFactory.createEmptyBorder(5, 8, 5, 8)));

		GridBagConstraints cell = new GridBagConstraints();
		cell.gridy = 0;
		cell.fill = GridBagConstraints.BOTH;
		cell.weightx = 1.0;
		statusPanel.add(createStatusCell("방 번호", roomValue, 76), cell);
		statusPanel.add(createStatusCell("라운드", roundLabel, 105), cell);
		cell.weightx = 2.4;
		JPanel wordCell = createStatusCell("제시어", wordLabel, 182);
		styleRoomButton(referenceButton, false);
		int referenceButtonWidth =
		        referenceButton.getFontMetrics(referenceButton.getFont()).stringWidth("참고 사진 숨기기");
		referenceButton.setPreferredSize(new Dimension(referenceButtonWidth + 20, 28));
		referenceButton.setVisible(false);
		wordCell.add(referenceButton, BorderLayout.EAST);
		statusPanel.add(wordCell, cell);
		cell.weightx = 1.6;
		statusPanel.add(timerCell, cell);

		JPanel top = new JPanel(new BorderLayout(0, 6));
		top.setOpaque(false);
		top.add(createGameHeader(), BorderLayout.NORTH);
		top.add(statusPanel, BorderLayout.CENTER);
		add(top, BorderLayout.NORTH);

		canvasPanel = new DrawingPanel();
		canvasPanel.setBorder(BorderFactory.createLineBorder(Color.LIGHT_GRAY));
		canvasPanel.setLayout(new GridBagLayout());

		canvasNoticeCard = createCanvasNoticeCard();
		canvasPanel.add(canvasNoticeCard);
		
		referenceButton.addActionListener(event -> {
		    boolean visible = referenceButton.isSelected();
		    canvasPanel.setReferenceImage(visible ? roundReferenceImage : null);
		    referenceButton.setText(visible ? "참고 사진 숨기기" : "참고 사진 보기");
		});

		drawingTools = canvasPanel.createToolsPanel();

		JPanel drawingArea = new JPanel(new BorderLayout());
		drawingArea.setOpaque(false);
		drawingArea.add(canvasPanel, BorderLayout.CENTER);
		drawingArea.add(drawingTools, BorderLayout.SOUTH);

		add(drawingArea, BorderLayout.CENTER);

		String[] columns = { "닉네임", "점수", "역할" };
		playerTable = new JTable(new DefaultTableModel(columns, 0));
		stylePlayerTable();


		JLabel playersTitle = new JLabel("참가자 목록");
		playersTitle.setFont(playersTitle.getFont().deriveFont(Font.BOLD, 16f));
		playersTitle.setForeground(new Color(0x163959));

		JScrollPane playerScroll = new JScrollPane(playerTable);
		playerScroll.setBorder(BorderFactory.createEmptyBorder());
		playerScroll.getViewport().setBackground(Color.WHITE);
		playerScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

		styleRoomButton(startGameButton, true);
		styleRoomButton(leaveRoomButton, false);
		startGameButton.addActionListener(event -> startGameAction.run());
		updateStartButton();

		JPanel playerActions = new JPanel(new GridLayout(1, 2, 8, 0));
		playerActions.setOpaque(false);
		playerActions.add(startGameButton);
		playerActions.add(leaveRoomButton);

		JPanel playersPanel = new JPanel(new BorderLayout(0, 5)) {
		    @Override
		    public Dimension getPreferredSize() {
		        Container parent = getParent();
		        int availableHeight = parent == null ? 0 : parent.getHeight();
		        int height = availableHeight > 0
		                ? Math.clamp(availableHeight * 2 / 5, 118, 190)
		                : 186;
		        return new Dimension(0, height);
		    }
		};
		playersPanel.setBackground(Color.WHITE);
		playersPanel.setBorder(BorderFactory.createCompoundBorder(
		        BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true),
		        BorderFactory.createEmptyBorder(6, 9, 6, 9)));
		playersPanel.add(playersTitle, BorderLayout.NORTH);
		playersPanel.add(playerScroll, BorderLayout.CENTER);
		playersPanel.add(playerActions, BorderLayout.SOUTH);

		JPanel sidePanel = new JPanel(new BorderLayout(0, 8)) {
		    @Override
		    public Dimension getPreferredSize() {
		        int width = Math.clamp(GameRoomPanel.this.getWidth() / 4, 220, 340);
		        return new Dimension(width, 0);
		    }
		};
		sidePanel.setOpaque(false);
		sidePanel.add(playersPanel, BorderLayout.NORTH);

		JPanel chatInputPanel = new JPanel(new BorderLayout(4, 0));
		chatInputPanel.setOpaque(false);
		JTextField chatInput = new JTextField();
		chatInput.setPreferredSize(new Dimension(0, 28));
		chatInput.setBackground(new Color(0xF4FAFF));
		chatInput.setBorder(BorderFactory.createCompoundBorder(
		        BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true),
		        BorderFactory.createEmptyBorder(0, 7, 0, 7)));

		JButton chatSendButton = new JButton("전송");
		styleRoomButton(chatSendButton, true);
		chatSendButton.setPreferredSize(new Dimension(58, 28));

		JLabel chatError = new JLabel("전송 실패. 연결을 확인하세요.");
		chatError.setForeground(new Color(0xA32121));
		chatError.setVisible(false);
		chatInputPanel.add(chatError, BorderLayout.SOUTH);

		ActionListener sendChat = event -> {
		    String body = chatInput.getText().strip();
		    if (chatSender == null || leaveRoomPending || body.isEmpty() || !chatSendButton.isEnabled()) {
		        return;
		    }

		    chatError.setVisible(false);
		    chatSendButton.setEnabled(false);
		    chatInput.setEditable(false);

		    // 같은 메시지의 중복 전송을 막고, 소켓 쓰기에 실패하면 다시 보낼 수 있도록 입력값을 남긴다.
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

		JLabel chatTitle = new JLabel("채팅");
		chatTitle.setFont(chatTitle.getFont().deriveFont(Font.BOLD, 16f));
		chatTitle.setForeground(new Color(0x163959));

		JScrollPane chatScroll = new JScrollPane(chatHistory);
		chatScroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xD8E9F7)));
		chatScroll.getViewport().setBackground(Color.WHITE);
		chatScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

		JPanel chatPanel = new JPanel(new BorderLayout(0, 5));
		chatPanel.setBackground(Color.WHITE);
		chatPanel.setBorder(BorderFactory.createCompoundBorder(
		        BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true),
		        BorderFactory.createEmptyBorder(6, 9, 6, 9)));
		chatPanel.add(chatTitle, BorderLayout.NORTH);
		chatPanel.add(chatScroll, BorderLayout.CENTER);
		chatPanel.add(chatInputPanel, BorderLayout.SOUTH);

		sidePanel.add(chatPanel, BorderLayout.CENTER);
		leaveRoomButton.setEnabled(false);
		leaveRoomButton.addActionListener(event -> requestLeaveRoom());

		add(sidePanel, BorderLayout.EAST);
		setDrawingAllowed(false);
	}
	
	private void stylePlayerTable() {
	    playerTable.setDefaultEditor(Object.class, null);
	    playerTable.setFont(playerTable.getFont().deriveFont(12f));
	    playerTable.setRowHeight(22);
	    playerTable.setFillsViewportHeight(true);
	    playerTable.setShowGrid(false);
	    playerTable.setIntercellSpacing(new Dimension(0, 1));

	    playerTable.getColumnModel().getColumn(0).setPreferredWidth(84);
	    playerTable.getColumnModel().getColumn(1).setPreferredWidth(72);
	    playerTable.getColumnModel().getColumn(2).setPreferredWidth(84);

	    JLabel header = new JLabel();
	    header.setOpaque(true);
	    header.setFont(playerTable.getFont().deriveFont(Font.BOLD));
	    header.setForeground(new Color(0x4F6E8B));
	    header.setBackground(new Color(0xE7F5FF));
	    header.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
	    playerTable.getTableHeader().setDefaultRenderer((table, value, selected, focused, row, column) -> {
	        header.setText(String.valueOf(value));
	        header.setHorizontalAlignment(
	                table.convertColumnIndexToModel(column) == 1 ? JLabel.RIGHT : JLabel.LEFT);
	        return header;
	    });
	    playerTable.getTableHeader().setPreferredSize(new Dimension(0, 24));
	    playerTable.getTableHeader().setReorderingAllowed(false);

	    DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
	        @Override
	        public Component getTableCellRendererComponent(JTable table, Object value,
	                boolean selected, boolean focused, int row, int column) {
	            super.getTableCellRendererComponent(table, value, selected, focused, row, column);

	            int modelRow = table.convertRowIndexToModel(row);
	            int modelColumn = table.convertColumnIndexToModel(column);
	            String nickname = (String) table.getModel().getValueAt(modelRow, 0);
	            boolean self = localNickname.equals(nickname);
	            boolean score = modelColumn == 1;
	            ScoreHighlight highlight = score ? scoreHighlights.get(nickname) : null;

	            String text = value == null ? "" : value.toString();
	            if (highlight != null) {
	                text += " +" + highlight.points();
	            } else if (modelColumn == 0 && self) {
	                text += " · 나";
	            }

	            setText(text);
	            setHorizontalAlignment(score ? JLabel.RIGHT : JLabel.LEFT);
	            setFont(table.getFont().deriveFont(
	                    self || score || modelColumn == 2 ? Font.BOLD : Font.PLAIN));
	            setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
	            setBackground(self || selected ? new Color(0xEAF5FF) : Color.WHITE);
	            setForeground(new Color(modelColumn == 2 ? 0x155A9F : 0x163959));

	            if (highlight != null) {
	                setBackground(new Color(0xDFF7E7));
	                setForeground(new Color(0x185D3D));
	            }
	            return this;
	        }
	    };
	    renderer.putClientProperty("html.disable", Boolean.TRUE);
	    playerTable.setDefaultRenderer(Object.class, renderer);
	}

	private static void styleRoomButton(AbstractButton button, boolean primary) {
	    button.setUI(button instanceof JToggleButton
	            ? new BasicToggleButtonUI()
	            : new BasicButtonUI());
	    button.setOpaque(true);
	    button.setPreferredSize(new Dimension(88, 28));
	    button.setFont(button.getFont().deriveFont(Font.BOLD, 13f));
	    button.setBorder(BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true));

	    Runnable applyColors = () -> {
	        if (button.isEnabled()) {
	            boolean highlighted = primary || button.isSelected();
	            button.setBackground(highlighted ? new Color(0x155A9F) : Color.WHITE);
	            button.setForeground(highlighted ? Color.WHITE : new Color(0x163959));
	        } else {
	            button.setBackground(new Color(0xEEF5FA));
	            button.setForeground(new Color(0x688198));
	        }
	    };

	    button.addItemListener(event -> applyColors.run());
	    button.addPropertyChangeListener("enabled", event -> applyColors.run());
	    applyColors.run();
	}
	
	private JPanel createCanvasNoticeCard() {
	    canvasNoticeLabel.setFont(canvasNoticeLabel.getFont().deriveFont(Font.BOLD, 17f));
	    canvasNoticeLabel.setForeground(new Color(0x163959));

	    canvasNoticeDetailLabel.setFont(canvasNoticeDetailLabel.getFont().deriveFont(13f));
	    canvasNoticeDetailLabel.setForeground(new Color(0x4F6E8B));

	    roundCountdownLabel.setFont(roundCountdownLabel.getFont().deriveFont(Font.BOLD, 30f));
	    roundCountdownLabel.setForeground(new Color(0x155A9F));
	    roundCountdownLabel.setVisible(false);

	    JPanel message = new JPanel(new BorderLayout(0, 5));
	    message.setOpaque(false);
	    message.add(canvasNoticeLabel, BorderLayout.CENTER);
	    message.add(canvasNoticeDetailLabel, BorderLayout.SOUTH);

	    JPanel card = new JPanel(new BorderLayout(0, 6)) {
	        @Override
	        public boolean contains(int x, int y) {
	            return false;
	        }

	        @Override
	        protected void paintComponent(Graphics graphics) {
	            super.paintComponent(graphics);

	            Graphics2D g = (Graphics2D) graphics.create();
	            try {
	                g.setRenderingHint(
	                        RenderingHints.KEY_ANTIALIASING,
	                        RenderingHints.VALUE_ANTIALIAS_ON);
	                g.setColor(Color.WHITE);
	                g.fillRoundRect(0, 0, getWidth(), getHeight(), 20, 20);
	                g.setColor(new Color(0xBFD8EC));
	                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 20, 20);
	            } finally {
	                g.dispose();
	            }
	        }
	    };

	    card.setOpaque(false);
	    card.setBorder(BorderFactory.createEmptyBorder(12, 20, 12, 20));
	    card.add(message, BorderLayout.CENTER);
	    card.add(roundCountdownLabel, BorderLayout.SOUTH);
	    card.setVisible(false);
	    return card;
	}

	private void showCanvasNotice(String title, String detail) {
	    canvasNoticeLabel.setText(title);
	    canvasNoticeDetailLabel.setText(detail);
	    canvasNoticeDetailLabel.setVisible(!detail.isEmpty());
	    canvasNoticeCard.setVisible(true);
	}

	private void hideCanvasNotice() {
	    canvasNoticeCard.setVisible(false);
	}
	
	private JPanel createGameHeader() {
	    JLabel title = new JLabel("낙서한판  |  게임방");
	    title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
	    title.setForeground(new Color(0x163959));

	    URL logoUrl = GameRoomPanel.class.getResource("/images/login-sketchbook.png");
	    if (logoUrl != null) {
	        Image logo = new ImageIcon(logoUrl).getImage();
	        title.setIcon(new ImageIcon(logo.getScaledInstance(38, 38, Image.SCALE_SMOOTH)));
	        title.setIconTextGap(10);
	    }

	    JLabel nickname = new JLabel(localNickname + "  ·  나");
	    nickname.putClientProperty("html.disable", Boolean.TRUE);
	    nickname.setFont(nickname.getFont().deriveFont(Font.BOLD, 14f));
	    nickname.setForeground(new Color(0x163959));
	    nickname.setOpaque(true);
	    nickname.setBackground(new Color(0xF0F8FF));
	    nickname.setBorder(BorderFactory.createCompoundBorder(
	            BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true),
	            BorderFactory.createEmptyBorder(6, 10, 6, 10)));

	    muteButton.setEnabled(false);
	    JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
	    actions.setOpaque(false);
	    roomModeLabel.setFont(roomModeLabel.getFont().deriveFont(Font.BOLD, 13f));
	    roomModeLabel.setForeground(new Color(0x155A9F));
	    roomModeLabel.setOpaque(true);
	    roomModeLabel.setBackground(new Color(0xF0F8FF));
	    roomModeLabel.setBorder(BorderFactory.createCompoundBorder(
	            BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true),
	            BorderFactory.createEmptyBorder(6, 10, 6, 10)));
	    actions.add(roomModeLabel);
	    actions.add(nickname);
	    actions.add(muteButton);

	    JPanel header = new JPanel(new BorderLayout(8, 0));
	    header.setBackground(new Color(0xD4ECFF));
	    header.setBorder(BorderFactory.createEmptyBorder(5, 12, 5, 8));
	    header.add(title, BorderLayout.WEST);
	    header.add(actions, BorderLayout.EAST);
	    return header;
	}
	
	void setRoomMode(String modeName) {
	    roomModeLabel.setText(modeName);
	}

	private static JPanel createStatusCell(String caption, JLabel value, int preferredWidth) {
	    JLabel heading = new JLabel(caption);
	    heading.setForeground(new Color(0x4F6E8B));
	    heading.setFont(heading.getFont().deriveFont(Font.BOLD, 12f));

	    value.setForeground(new Color(0x163959));
	    value.setFont(value.getFont().deriveFont(Font.BOLD, 15f));

	    JPanel cell = new JPanel(new BorderLayout(8, 1));
	    cell.setOpaque(false);
	    cell.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
	    cell.setPreferredSize(new Dimension(preferredWidth, 30));
	    cell.setMinimumSize(new Dimension(0, 30));
	    cell.add(heading, BorderLayout.WEST);
	    cell.add(value, BorderLayout.CENTER);
	    return cell;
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
	    // PLAYERS에는 닉네임만 오므로 참가자 목록을 다시 만들 때 기존 점수를 닉네임으로 찾아 유지한다.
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

	// 퇴장 응답을 기다리는 동안 방 나가기·게임 시작·그리기 입력을 잠근다.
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

	// 게임 모드에 따른 총 라운드 수는 서버의 GAME_STARTED 응답에 맞춘다.
	void handleGameStarted(int totalRounds) {
	    this.totalRounds = totalRounds;
	    startGamePending = false;
	    setWaitingForGame(false);
	    roundLabel.setText("— / " + this.totalRounds);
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
	    canvasPanel.setDrawingAllowed(allowed && !leaveRoomPending);
	    referenceButton.setEnabled(allowed && !leaveRoomPending);
	}
	
	// 출제자 화면도 서버의 DRAW_NOTIFY 또는 CLEAR_NOTIFY를 받은 뒤에 그림을 갱신한다.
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
	
	// 출제자 퇴장으로 같은 회차를 다시 시작할 때도 서버는 새 ID를 보내므로 ID로 중복 시작을 거른다.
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
		resetReferenceImage();
		clearScoreHighlights();
		clearRoundCountdown();
		wordLetterCount = 0;
	    boolean firstRound = currentRoundNumber == 0 && roundNumber == 1;
	    gameStartNoticeTimer.stop();

	    setWaitingForGame(false);
	    currentRoundNumber = roundNumber;
	    lastRoundAnswer = "—";
	    currentDrawerNickname = drawerNickname;
	    hideCanvasNotice();
	    canvasPanel.clearDrawing();
	    setDrawingAllowed(localNickname.equals(currentDrawerNickname));
	    wordLabel.setText("—");
	    roundLabel.setText(roundNumber + " / " + totalRounds);
	    timeBar.setMaximum(roundSeconds);
	    updateRemainingTime(roundSeconds);
	    updatePlayerRoles();

	    if (firstRound) {
	    	showCanvasNotice("게임이 시작되었습니다!", "");
	        gameStartNoticeTimer.restart();
	    }
	}

	boolean isGameInProgress() {
	    return !waitingForGame;
	}

	void handleRoundEnd(String reason, String answer) {
	    // 마지막 라운드가 끝나면 다음 라운드 카운트다운 없이 서버의 최종 결과를 기다린다.
	    int transitionSeconds = currentRoundNumber == totalRounds ? 0 : 3;
	    showRoundEnd(answer, transitionSeconds, "TIMEOUT".equals(reason));
	}

	void handleGameCompleted(List<FinalStanding> standings) {
	    showGameCompleted(standings, lastRoundAnswer);
	}
	
	private void showRoundEnd(String answer, int transitionSeconds, boolean timedOut) {
		resetReferenceImage();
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

	    String title = timedOut ? "시간이 초과됐습니다." : "라운드가 종료됐습니다.";
	    String detail = "정답은 " + answer + "입니다.";
	    showCanvasNotice(title, detail);

	    if (timedOut) {
	        appendSystemMessage(title + " " + detail);
	    }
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

	    roundCountdownLabel.setText(seconds + "초");
	    roundCountdownLabel.setVisible(true);
	}

	private void clearRoundCountdown() {
	    roundTransitionActive = false;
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
		resetReferenceImage();
		clearScoreHighlights();
		clearRoundCountdown();
		roundTransitionActive = transitionSeconds > 0;
		wordLetterCount = 0;
		gameStartNoticeTimer.stop();
	    currentDrawerNickname = null;
	    setDrawingAllowed(false);
	    updatePlayerRoles();
	    canvasPanel.clearDrawing();
	    wordLabel.setText("—");
	    timeLabel.setText("라운드 취소");
	    timeBar.setValue(0);
	    showCanvasNotice("출제자가 퇴장했습니다.", "같은 라운드를 다시 시작합니다.");
	    if (audio != null) {
	        audio.playNotice();
	    }
	}
	
	void showWord(String word) {
	    if (!localNickname.equals(currentDrawerNickname)) {
	        return;
	    }

	    wordLabel.setText(word);
	    resetReferenceImage();
	    // 출제자의 제시어를 키로 클라이언트에 포함된 참고 사진을 찾는다.
	    roundReferenceImage = ReferenceImages.load(word);
	    referenceButton.setVisible(roundReferenceImage != null);
	}

	void resetReferenceImage() {
	    roundReferenceImage = null;
	    referenceButton.setSelected(false);
	    referenceButton.setText("참고 사진 보기");
	    referenceButton.setVisible(false);
	    canvasPanel.setReferenceImage(null);
	}

	void showWordLength(int letterCount) {
	    if (currentDrawerNickname != null && !localNickname.equals(currentDrawerNickname)
	            && letterCount > 0) {
	        wordLetterCount = letterCount;
	        wordLabel.setText(wordLetterCount + "글자");
	    }
	}

	void showWordHint(String hint) {
	    if (currentDrawerNickname == null || localNickname.equals(currentDrawerNickname)
	            || wordLetterCount <= 0 || hint == null || hint.isBlank()) {
	        return;
	    }

	    wordLabel.setText("초성: " + hint);
	}
	
	void updateRemainingTime(int remainingSeconds) {
	    timeBar.setValue(remainingSeconds);
	    timeLabel.setText(timeBar.getValue() + "초");
	}
	
	// CORRECT_NOTIFY의 획득 점수는 잠깐 강조하고, 참가자 표의 누적 점수는 SCORES로 갱신한다.
	void showCorrectAnswer(String nickname, int rank, int earnedPoints) {
		if (audio != null) {
		    audio.playCorrect();
		}
		chatHistory.appendCorrect(nickname + "님이 " + rank + "번째로 정답을 맞혔습니다. (+"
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
		resetReferenceImage();
		clearScoreHighlights();
		clearRoundCountdown();
		wordLetterCount = 0;
		gameStartNoticeTimer.stop();
	    currentRoundNumber = 0;
	    currentDrawerNickname = null;
	    hideCanvasNotice();
	    wordLabel.setText("—");
	    roundLabel.setText("—");
	    timeLabel.setText("—");
	    timeBar.setValue(0);
	    setDrawingAllowed(false);
	    updatePlayerRoles();
	    setWaitingForGame(true);
	}
	
	void appendChatMessage(String nickname, String body) {
	    chatHistory.appendChat(nickname, body);
	}

	void appendSystemMessage(String body) {
	    chatHistory.appendSystem(body);
	}
}