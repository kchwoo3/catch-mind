package com.catchmind.client;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

public class ClientMain {
	private enum RoomMode {
	    NORMAL("기본전"),
	    SPEED("스피드전"),
	    THEME("테마전");

	    private final String label;

	    RoomMode(String label) {
	        this.label = label;
	    }

	    @Override
	    public String toString() {
	        return label;
	    }
	}

	private enum RoomTheme {
	    FOOD("음식"),
	    ANIMAL("동물"),
	    OBJECT("사물"),
	    VEHICLE("탈것"),
	    SPACE("우주"),
	    NATURE("자연"),
	    SPORTS("스포츠"),
	    INSTRUMENT("악기"),
	    JOB("직업"),
	    CHARACTER("캐릭터");

	    private final String label;

	    RoomTheme(String label) {
	        this.label = label;
	    }

	    static RoomTheme fromCode(String code) {
	        for (RoomTheme theme : values()) {
	            if (theme.name().equals(code)) {
	                return theme;
	            }
	        }
	        return null;
	    }

	    @Override
	    public String toString() {
	        return label;
	    }
	}

	private record RoomSettings(RoomMode mode, RoomTheme theme) {
	    String displayName() {
	        return theme == null ? mode.toString() : mode + " · " + theme;
	    }
	}

	private record RoomInfo(String id, String name, RoomSettings settings) {
	    @Override
	    public String toString() {
	        return name + "  ·  " + settings.displayName();
	    }
	}

	private static RoomSettings readRoomSettings(String modeCode, String themeCode) {
	    // 기본전·스피드전의 테마 값은 NONE이고, 테마전에는 등록된 테마 코드가 필요하다.
	    RoomTheme theme = RoomTheme.fromCode(themeCode);
	    return switch (modeCode) {
	        case "NORMAL" -> "NONE".equals(themeCode) ? new RoomSettings(RoomMode.NORMAL, null) : null;
	        case "SPEED" -> "NONE".equals(themeCode) ? new RoomSettings(RoomMode.SPEED, null) : null;
	        case "THEME" -> theme != null ? new RoomSettings(RoomMode.THEME, theme) : null;
	        default -> null;
	    };
	}

	private static RoomInfo[] readRoomList(String[] parts) {
	    // ROOMS는 방 ID·이름·모드·테마를 네 필드씩 반복한다. 필드가 없으면 빈 방 목록이다.
	    if ((parts.length - 1) % 4 != 0) {
	        return null;
	    }

	    List<RoomInfo> rooms = new ArrayList<>();
	    for (int index = 1; index < parts.length; index += 4) {
	        String id = parts[index];
	        String name = parts[index + 1];
	        RoomSettings settings = readRoomSettings(parts[index + 2], parts[index + 3]);
	        if (!id.isBlank() && !name.isBlank() && settings != null) {
	            rooms.add(new RoomInfo(id, name, settings));
	        }
	    }
	    return rooms.toArray(RoomInfo[]::new);
	}

	private static void handleGameRoomMessage(GameRoomPanel gameRoom, String[] parts) {
		try {
			switch (parts[0]) {
			case "SCORES" -> handleScores(gameRoom, parts);
			case "GAME_END" -> handleGameEnd(gameRoom, parts);
			default -> handleRoundMessage(gameRoom, parts);
			}
		} catch (NumberFormatException ex) {
			System.out.println("잘못된 게임 메시지 = " + Arrays.toString(parts));
		}
	}

	private static void handleRoundMessage(GameRoomPanel gameRoom, String[] parts) {
		String type = parts[0];
		int expectedLength = switch (type) {
		case "ROUND_START", "CORRECT_NOTIFY" -> 5;
		case "ROUND_END", "ROUND_CANCEL" -> 4;
		case "DRAW_NOTIFY" -> 8;
		case "CLEAR_NOTIFY" -> 2;
		default -> 3;
		};

		if (parts.length != expectedLength) {
			return;
		}

		int roundId = Integer.parseInt(parts[1]);

		if ("ROUND_START".equals(type)) {
			int roundNumber = Integer.parseInt(parts[2]);
			int roundSeconds = Integer.parseInt(parts[4]);
			gameRoom.handleRoundStart(roundId, roundNumber, parts[3], roundSeconds);
			return;
		}
		
		// 종료·취소 후에는 출제자 정보가 지워지므로 카운트다운을 진행 중 라운드 검사보다 먼저 처리한다.
		if ("ROUND_COUNTDOWN".equals(type)) {
		    gameRoom.handleRoundCountdown(roundId, Integer.parseInt(parts[2]));
		    return;
		}

		if (!gameRoom.isCurrentRound(roundId)) {
			return;
		}

		switch (type) {
		case "WORD" -> gameRoom.showWord(parts[2]);
		case "WORD_LENGTH" -> gameRoom.showWordLength(Integer.parseInt(parts[2]));
		case "ROUND_HINT" -> gameRoom.showWordHint(parts[2]);
		case "ROUND_TIME" -> gameRoom.updateRemainingTime(Integer.parseInt(parts[2]));
		case "DRAW_NOTIFY" -> handleDrawingSegment(gameRoom, parts);
		case "CLEAR_NOTIFY" -> gameRoom.showDrawingCleared();
		case "CORRECT_NOTIFY" ->
			gameRoom.showCorrectAnswer(parts[2], Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
		case "ROUND_END" -> {
			if ("ALL_CORRECT".equals(parts[2]) || "TIMEOUT".equals(parts[2])) {
				gameRoom.handleRoundEnd(parts[2], parts[3]);
			}
		}
		case "ROUND_CANCEL" -> {
			if ("DRAWER_LEFT".equals(parts[2])) {
				gameRoom.showRoundCancelled(Integer.parseInt(parts[3]));
			}
		}
		}
	}

	private static void handleDrawingSegment(GameRoomPanel gameRoom, String[] parts) {
	    String colorCode = parts[6];
	    if (colorCode.length() != 7 || colorCode.charAt(0) != '#') {
	        return;
	    }

	    Color color = Color.decode(colorCode);
	    int width = Integer.parseInt(parts[7]);
	    if (width != 2 && width != 4 && width != 8
	            && !(width == 16 && Color.WHITE.equals(color))) {
	        return;
	    }

	    gameRoom.showDrawingSegment(
	            Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
	            Integer.parseInt(parts[4]), Integer.parseInt(parts[5]),
	            color, width);
	}
	
	private static void handleScores(GameRoomPanel gameRoom, String[] parts) {
		if (parts.length % 2 == 0) {
			return;
		}

		Map<String, Integer> scores = new HashMap<>();
		for (int index = 1; index < parts.length; index += 2) {
			scores.put(parts[index], Integer.parseInt(parts[index + 1]));
		}

		gameRoom.updateScores(scores);
	}

	private static void handleGameEnd(GameRoomPanel gameRoom, String[] parts) {
		if (!gameRoom.isGameInProgress() || parts.length < 2) {
			return;
		}

		if (parts.length == 2 && "NOT_ENOUGH_PLAYERS".equals(parts[1])) {
			gameRoom.showGameAbortedForTooFewPlayers();
			return;
		}

		if (!"COMPLETED".equals(parts[1]) || parts.length < 5 || (parts.length - 2) % 3 != 0) {
			return;
		}

		// 정상 종료 응답은 닉네임·최종 점수·순위가 한 묶음이며, 순위는 서버가 결정한다.
		List<GameRoomPanel.FinalStanding> standings = new ArrayList<>();
		for (int index = 2; index < parts.length; index += 3) {
			standings.add(new GameRoomPanel.FinalStanding(parts[index], Integer.parseInt(parts[index + 1]),
					Integer.parseInt(parts[index + 2])));
		}

		gameRoom.handleGameCompleted(standings);
	}

	private static void styleLobbyUsers(JList<String> list, String localNickname) {
	    JLabel name = new JLabel();
	    name.putClientProperty("html.disable", Boolean.TRUE);
	    name.setForeground(new Color(0x163959));
	    name.setIconTextGap(10);

	    URL avatarUrl = ClientMain.class.getResource("/images/player-icon.png");
	    if (avatarUrl != null) {
	        Image image = new ImageIcon(avatarUrl).getImage();
	        name.setIcon(new ImageIcon(image.getScaledInstance(30, 30, Image.SCALE_SMOOTH)));
	    }

	    JLabel badge = new JLabel("나", JLabel.CENTER);
	    badge.setOpaque(true);
	    badge.setBackground(new Color(0x155A9F));
	    badge.setForeground(Color.WHITE);
	    badge.setFont(badge.getFont().deriveFont(Font.BOLD, 12f));
	    badge.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));

	    JPanel badgePosition = new JPanel(new GridBagLayout());
	    badgePosition.setOpaque(false);
	    badgePosition.add(badge);

	    JPanel row = new JPanel(new BorderLayout(10, 0));
	    row.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
	    row.add(name, BorderLayout.CENTER);
	    row.add(badgePosition, BorderLayout.EAST);

	    list.setFixedCellHeight(46);
	    list.setCellRenderer((users, nickname, index, selected, focused) -> {
	        boolean self = localNickname.equals(nickname);
	        row.setBackground(self ? new Color(0xE4F3FF)
	                : selected ? new Color(0xF0F8FF) : Color.WHITE);
	        name.setText(nickname);
	        name.setFont(users.getFont().deriveFont(self ? Font.BOLD : Font.PLAIN, 15f));
	        badgePosition.setVisible(self);
	        return row;
	    });
	}
	
	private static JPanel createLoginField(String text, JTextField input) {
	    JLabel label = new JLabel(text);
	    label.setLabelFor(input);
	    label.setForeground(new Color(0x163959));
	    label.setFont(label.getFont().deriveFont(Font.BOLD, 14f));

	    input.setPreferredSize(new Dimension(250, 36));
	    input.setFont(input.getFont().deriveFont(15f));
	    input.setBorder(BorderFactory.createCompoundBorder(
	            BorderFactory.createLineBorder(new Color(0xBFD8EC)),
	            BorderFactory.createEmptyBorder(0, 10, 0, 10)));

	    JPanel field = new JPanel(new BorderLayout(0, 5));
	    field.setOpaque(false);
	    field.add(label, BorderLayout.NORTH);
	    field.add(input, BorderLayout.CENTER);
	    return field;
	}
	
	public static void main(String[] args) {
		SwingUtilities.invokeLater(() -> {
			JFrame frame = new JFrame("낙서한판 로그인");
			URL windowIconUrl = ClientMain.class.getResource("/images/login-sketchbook.png");
			if (windowIconUrl != null) {
			    frame.setIconImage(new ImageIcon(windowIconUrl).getImage());
			}
			GameAudio audio = new GameAudio();
			frame.addWindowListener(new WindowAdapter() {
			    @Override
			    public void windowClosing(WindowEvent event) {
			        audio.close();
			    }
			});
			frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
			frame.setSize(900, 540);
			frame.setLocationRelativeTo(null);
			JTextField ipField = new JTextField("127.0.0.1", 12);
			JTextField portField = new JTextField("5000", 12);
			JTextField nicknameField = new JTextField(12);

			JPanel panel = new JPanel(new GridLayout(0, 1, 0, 12));
			panel.setOpaque(false);
			panel.add(createLoginField("서버 IP", ipField));
			panel.add(createLoginField("포트", portField));
			panel.add(createLoginField("닉네임", nicknameField));

			JButton connectButton = new JButton("접속");

			connectButton.addActionListener(event -> {
				String ip = ipField.getText();
				String portText = portField.getText().trim();
				int port;

				try {
					port = Integer.parseInt(portText);
				} catch (NumberFormatException ex) {
					JOptionPane.showMessageDialog(frame, "포트를 정수로 입력하세요.");
					return;
				}

				if (port < 1 || port > 65535) {
					JOptionPane.showMessageDialog(frame, "포트는 1~65535 사이여야 합니다.");
					return;
				}
				String nickname = nicknameField.getText().trim();

				System.out.println("서버 IP = " + ip);
				System.out.println("포트 = " + port);
				System.out.println("닉네임 = " + nickname);

				JList<RoomInfo> roomList = new JList<>();
				JList<String> lobbyUserList = new JList<>();
				JPanel lobbyPanel = new JPanel(new BorderLayout(14, 14));

				JButton refreshButton = new JButton("새로고침");
				refreshButton.setEnabled(false);

				new Thread(() -> {
					try (ExecutorService chatSendExecutor = Executors.newSingleThreadExecutor();
							Socket socket = new Socket()) {
						socket.connect(new InetSocketAddress(ip, port), 3000);
						System.out.println("TCP 연결 성공");

						socket.setSoTimeout(3000);

						BufferedReader reader = new BufferedReader(
								new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
						BufferedWriter writer = new BufferedWriter(
								new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

						writer.write("LOGIN|" + nickname + "\n");
						writer.flush();
						String response = reader.readLine();
						System.out.println("서버 응답 = " + response);
						if ("LOGIN_OK".equals(response)) {
							SwingUtilities.invokeLater(() -> {
								lobbyPanel.setBackground(new Color(0xDDF3FF));
								lobbyPanel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

								JLabel lobbyTitle = new JLabel("낙서한판  |  대기실");
								lobbyTitle.setFont(lobbyTitle.getFont().deriveFont(Font.BOLD, 24f));
								lobbyTitle.setForeground(new Color(0x16366D));

								URL lobbyIconUrl = ClientMain.class.getResource("/images/login-sketchbook.png");
								if (lobbyIconUrl != null) {
									Image icon = new ImageIcon(lobbyIconUrl).getImage();
									lobbyTitle
											.setIcon(new ImageIcon(icon.getScaledInstance(44, 44, Image.SCALE_SMOOTH)));
									lobbyTitle.setIconTextGap(10);
								}

								JPanel lobbyHeader = new JPanel(new BorderLayout());
								lobbyHeader.setBackground(new Color(0xD4ECFF));
								lobbyHeader.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
								lobbyHeader.add(lobbyTitle, BorderLayout.WEST);
								JLabel myNickname = new JLabel(nickname + "  ·  나");
								myNickname.setFont(myNickname.getFont().deriveFont(Font.BOLD, 14f));
								myNickname.setForeground(new Color(0x163959));

								JPanel headerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
								headerActions.setOpaque(false);
								headerActions.add(myNickname);
								headerActions.add(audio.createMuteButton());
								lobbyHeader.add(headerActions, BorderLayout.EAST);
								lobbyPanel.add(lobbyHeader, BorderLayout.NORTH);

								JPanel roomsPanel = new JPanel(new BorderLayout(0, 8));
								roomsPanel.setBackground(Color.WHITE);
								roomsPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
								roomsPanel.add(new JLabel("방 목록"), BorderLayout.NORTH);
								roomsPanel.add(new JScrollPane(roomList), BorderLayout.CENTER);
								lobbyPanel.add(roomsPanel, BorderLayout.CENTER);

								JPanel lobbyUsersPanel = new JPanel(new BorderLayout(0, 8));
								lobbyUsersPanel.setBackground(Color.WHITE);
								lobbyUsersPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
								lobbyUsersPanel.add(new JLabel("접속자 목록"), BorderLayout.NORTH);
								styleLobbyUsers(lobbyUserList, nickname);
								lobbyUsersPanel.add(new JScrollPane(lobbyUserList), BorderLayout.CENTER);
								lobbyUsersPanel.setPreferredSize(new Dimension(220, 0));
								lobbyPanel.add(lobbyUsersPanel, BorderLayout.EAST);

								refreshButton.addActionListener(refreshEvent -> {
									refreshButton.setEnabled(false);

									new Thread(() -> {
										try {
											writer.write("LIST_ROOMS\n");
											writer.flush();
										} catch (IOException ex) {
											System.out.println("방 목록 요청 실패 = " + ex.getMessage());
										}
									}).start();
								});

								JButton createRoomButton = new JButton("방 만들기");

								createRoomButton.addActionListener(createEvent -> {
									JTextField roomNameField = new JTextField(18);
									JComboBox<RoomMode> modeSelect = new JComboBox<>(RoomMode.values());
									modeSelect.setSelectedItem(RoomMode.NORMAL);

									JComboBox<RoomTheme> themeSelect = new JComboBox<>(RoomTheme.values());

									JPanel modeFields = new JPanel(new GridLayout(0, 1, 0, 6));
									modeFields.add(new JLabel("방 제목"));
									modeFields.add(roomNameField);
									modeFields.add(new JLabel("게임 모드"));
									modeFields.add(modeSelect);

									JPanel themeFields = new JPanel(new GridLayout(0, 1, 0, 6));
									themeFields.add(new JLabel("테마전 주제"));
									themeFields.add(themeSelect);
									themeFields.setVisible(false);

									JPanel createForm = new JPanel(new BorderLayout(0, 8));
									createForm.add(modeFields, BorderLayout.NORTH);
									createForm.add(themeFields, BorderLayout.SOUTH);

									modeSelect.addActionListener(modeEvent -> {
									    themeFields.setVisible(modeSelect.getSelectedItem() == RoomMode.THEME);
									    Window dialog = SwingUtilities.getWindowAncestor(createForm);
									    if (dialog != null) {
									        dialog.pack();
									    }
									});

									int result = JOptionPane.showConfirmDialog(frame, createForm,
									        "방 만들기", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
									if (result != JOptionPane.OK_OPTION) {
									    return;
									}

									String roomName = roomNameField.getText().strip();
									if (roomName.isEmpty()) {
										JOptionPane.showMessageDialog(frame, "방 제목을 입력하세요.");
										return;
									}

									if (roomName.contains("|") || roomName.contains("\n") || roomName.contains("\r")) {
										JOptionPane.showMessageDialog(frame, "방 제목에는 |와 줄바꿈을 넣을 수 없습니다.");
										return;
									}

									RoomMode mode = (RoomMode) modeSelect.getSelectedItem();
									RoomTheme theme = (RoomTheme) themeSelect.getSelectedItem();
									String themeCode = mode == RoomMode.THEME ? theme.name() : "NONE";
									String request = "CREATE_ROOM|" + roomName + "|" + mode.name() + "|" + themeCode;
									System.out.println("방 생성 요청 = " + request);
									new Thread(() -> {
										try {
											writer.write(request + "\n");
											writer.flush();
										} catch (IOException ex) {
											System.out.println("방 생성 요청 실패 = " + ex.getMessage());
										}
									}).start();
								});

								JButton quickJoinButton = new JButton("빠른 입장");
								quickJoinButton.addActionListener(joinEvent -> {
									RoomInfo selectedRoom = roomList.getSelectedValue();

									if (selectedRoom == null) {
										JOptionPane.showMessageDialog(frame, "입장할 방을 선택하세요.");
										return;
									}

									String request = "JOIN_ROOM|" + selectedRoom.id();
									new Thread(() -> {
										try {
											writer.write(request + "\n");
											writer.flush();
											System.out.println("방 입장 요청 전송 = " + request);
										} catch (IOException ex) {
											System.out.println("방 입장 요청 실패 = " + ex.getMessage());
										}
									}).start();
								});

								JPanel lobbyButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
								lobbyButtons.setOpaque(false);
								lobbyButtons.add(refreshButton);
								lobbyButtons.add(createRoomButton);
								lobbyButtons.add(quickJoinButton);
								lobbyPanel.add(lobbyButtons, BorderLayout.SOUTH);

								frame.setContentPane(lobbyPanel);
								frame.setTitle("낙서한판 대기실 - " + nickname);
								frame.setSize(1080, 660);
								frame.setLocationRelativeTo(null);
								frame.addWindowListener(new WindowAdapter() {
									@Override
									public void windowClosing(WindowEvent event) {
										try {
											socket.close();
										} catch (IOException ex) {
											System.out.println("소켓 종료 중 오류 = " + ex.getMessage());
										}
									}
								});
								frame.revalidate();
								frame.repaint();
							});
							writer.write("LIST_ROOMS\n");
							writer.flush();

							// 로그인 이후에는 대기실에 새 메시지가 없는 동안에도 연결을 유지한다.
							socket.setSoTimeout(0);

							String roomResponse;
							while ((roomResponse = reader.readLine()) != null) {
								System.out.println("서버 메시지 = " + roomResponse);
								if (roomResponse.startsWith("CHAT|")) {
									// 본문에 들어 있는 |도 채팅 내용으로 남도록 메시지 이름과 닉네임까지만 분리한다.
									String[] chat = roomResponse.split("\\|", 3);

									if (chat.length == 3) {
										SwingUtilities.invokeLater(() -> {
											if (frame.getContentPane() instanceof GameRoomPanel gameRoom) {
												gameRoom.appendChatMessage(chat[1], chat[2]);
											}
										});
									}

									continue;
								}

								if (roomResponse.startsWith("CHAT_NOTIFY|")) {
									String[] notice = roomResponse.split("\\|", 2);

									if (notice.length == 2) {
										SwingUtilities.invokeLater(() -> {
											if (frame.getContentPane() instanceof GameRoomPanel gameRoom) {
												gameRoom.appendSystemMessage(notice[1]);
											}
										});
									}

									continue;
								}
								String[] parts = roomResponse.split("\\|", -1);
								if ("GAME_STARTED".equals(parts[0]) && parts.length == 2) {
									try {
										int totalRounds = Integer.parseInt(parts[1]);

										if (totalRounds > 0) {
											SwingUtilities.invokeLater(() -> {
												if (frame.getContentPane() instanceof GameRoomPanel gameRoom) {
													gameRoom.handleGameStarted(totalRounds);
												}
											});
										}
									} catch (NumberFormatException ex) {
										System.out.println("잘못된 게임 시작 응답 = " + roomResponse);
									}

									continue;
								}

								if ("ERROR".equals(parts[0]) && parts.length == 2) {
									String errorCode = parts[1];
									String message = switch (errorCode) {
									case "NOT_HOST" -> "방장만 게임을 시작할 수 있습니다.";
									case "NOT_ENOUGH_PLAYERS" -> "참가자가 3명 이상이어야 합니다.";
									case "GAME_IN_PROGRESS" -> "이미 게임이 진행 중입니다.";
									case "NOT_IN_ROOM" -> "게임방에 입장한 상태에서 시작할 수 있습니다.";
									case "UNKNOWN_COMMAND" -> "현재 서버에서 게임 시작 요청을 처리하지 못했습니다.";
									case "INVALID_GAME_MODE" -> "지원하지 않는 게임 모드입니다.";
									case "INVALID_THEME" -> "선택한 모드에 맞는 테마를 지정해 주세요.";
									case "ROOM_FULL" -> "게임방의 정원이 찼습니다.";
									case "ROOM_NOT_FOUND" -> "입장할 게임방을 찾을 수 없습니다.";
									default -> null;
									};

									if (message != null) {
										SwingUtilities.invokeLater(() -> {
											if (frame.getContentPane() instanceof GameRoomPanel gameRoom) {
												if ("NOT_IN_ROOM".equals(errorCode) && gameRoom.isLeaveRoomPending()) {
												    gameRoom.showLeaveRoomFailure("서버에서 현재 참가 중인 방을 찾지 못했습니다.");
												} else {
												    gameRoom.showStartGameFailure(message);
												}
											} else if ("INVALID_GAME_MODE".equals(errorCode)
											        || "INVALID_THEME".equals(errorCode)) {
											    JOptionPane.showMessageDialog(frame, message, "방 생성 실패",
											            JOptionPane.WARNING_MESSAGE);
											} else if ("ROOM_FULL".equals(errorCode)
													|| "ROOM_NOT_FOUND".equals(errorCode)
													|| "GAME_IN_PROGRESS".equals(errorCode)) {
												JOptionPane.showMessageDialog(frame, message, "입장 실패",
														JOptionPane.WARNING_MESSAGE);
											}
										});
									}
									continue;
								}
								boolean gameRoomMessage = switch (parts[0]) {
								case "ROUND_START", "WORD", "WORD_LENGTH", "ROUND_COUNTDOWN", "ROUND_HINT", "ROUND_TIME", "CORRECT_NOTIFY", "SCORES",
						        "ROUND_END", "ROUND_CANCEL", "GAME_END", "DRAW_NOTIFY", "CLEAR_NOTIFY" -> true;
								default -> false;
								};

								// 화면을 갱신하는 Swing 스레드에서 현재 게임방이 열려 있는지 다시 확인한다.
								if (gameRoomMessage) {
									SwingUtilities.invokeLater(() -> {
										if (frame.getContentPane() instanceof GameRoomPanel gameRoom) {
											handleGameRoomMessage(gameRoom, parts);
										}
									});
									continue;
								}
								if ("PLAYERS".equals(parts[0])) {
									String[] players = Arrays.copyOfRange(parts, 1, parts.length);

									SwingUtilities.invokeLater(() -> {
										if (frame.getContentPane() instanceof GameRoomPanel gameRoom) {
											gameRoom.updatePlayers(players);
										}
									});

									continue;
								}
								// 서버가 대기실 접속자 전체를 보내므로 받을 때마다 기존 목록을 교체한다.
								if ("LOBBY_USERS".equals(parts[0])) {
									String[] users = Arrays.copyOfRange(parts, 1, parts.length);

									SwingUtilities.invokeLater(() -> lobbyUserList.setListData(users));
									continue;
								}
								// 퇴장 성공 응답을 받으면 로그인 연결을 유지한 채 기존 대기실 화면으로 돌아간다.
								if ("LEAVE_OK".equals(parts[0]) && parts.length == 1) {
								    SwingUtilities.invokeLater(() -> {
								        if (frame.getContentPane() instanceof GameRoomPanel gameRoom
								                && gameRoom.isLeaveRoomPending()) {
								        	gameRoom.resetReferenceImage();
								        	audio.playLobbyMusic();
								            frame.setContentPane(lobbyPanel);
								            frame.setTitle("낙서한판 대기실 - " + nickname);
								            frame.revalidate();
								            frame.repaint();
								        }
								    });
								    continue;
								}
								// 서버는 방 생성·입장 응답을 PLAYERS와 SCORES보다 먼저 보내 해당 화면을 준비할 수 있게 한다.
								boolean enteringRoom = "ROOM_CREATED".equals(parts[0]) || "JOIN_OK".equals(parts[0]);
								if (enteringRoom) {
								    if (parts.length != 4 || parts[1].isBlank()) {
								        continue;
								    }

								    String roomId = parts[1];
								    RoomSettings settings = readRoomSettings(parts[2], parts[3]);
								    if (settings == null) {
								        continue;
								    }

								    SwingUtilities.invokeLater(() -> {
								        GameRoomPanel gameRoom = new GameRoomPanel(roomId, nickname);
								        gameRoom.setRoomMode(settings.displayName());
										gameRoom.setGameAudio(audio);

										// 게임방 요청을 한 스레드에서 순서대로 써 여러 명령의 내용이 소켓에서 섞이지 않게 한다.
										Function<String, CompletableFuture<Void>> sendRoomCommand = command -> {
											try {
												return CompletableFuture.runAsync(() -> {
													try {
														writer.write(command + "\n");
														writer.flush();
													} catch (IOException ex) {
														throw new CompletionException(ex);
													}
												}, chatSendExecutor);
											} catch (RejectedExecutionException ex) {
												return CompletableFuture.failedFuture(ex);
											}
										};

										gameRoom.setChatSender(body -> sendRoomCommand.apply("CHAT|" + body));
										
										gameRoom.setDrawingSender(command -> sendRoomCommand.apply(command).exceptionally(error -> {
										    System.out.println("그림 전송 실패 = " + error.getMessage());
										    return null;
										}));
										
										gameRoom.setStartGameAction(() -> {
											gameRoom.setStartGamePending(true);

											sendRoomCommand.apply("START_GAME").whenComplete((result, error) -> {
												if (error != null) {
													SwingUtilities.invokeLater(() -> gameRoom
															.showStartGameFailure("게임 시작 요청을 보내지 못했습니다."));
												}
											});
										});
										gameRoom.setLeaveRoomAction(() ->
								        sendRoomCommand.apply("LEAVE_ROOM").whenComplete((result, error) -> {
								            if (error != null) {
								                SwingUtilities.invokeLater(() ->
								                        gameRoom.showLeaveRoomFailure("방 나가기 요청을 보내지 못했습니다."));
								            }
								        }));
										frame.setContentPane(gameRoom);
										frame.setTitle("낙서한판 - 방 " + roomId + " - " + nickname);
										frame.setSize(1080, 660);
										frame.setLocationRelativeTo(null);
										frame.revalidate();
										frame.repaint();
									});

									continue;
								}

								if (!"ROOMS".equals(parts[0])) {
								    continue;
								}

								RoomInfo[] rooms = readRoomList(parts);
								if (rooms == null) {
								    continue;
								}

								SwingUtilities.invokeLater(() -> {
									roomList.setListData(rooms);
									refreshButton.setEnabled(true);
								});
							}

							System.out.println("서버 연결이 종료됐습니다.");
							SwingUtilities.invokeLater(() -> {
							    if (frame.getContentPane() instanceof GameRoomPanel gameRoom) {
							        gameRoom.showLeaveRoomFailure("응답을 받기 전에 서버 연결이 종료됐습니다.");
							    }
							});
						} else {
							SwingUtilities.invokeLater(() -> {
								JOptionPane.showMessageDialog(frame, "로그인에 실패했습니다.");
							});
						}
					} catch (IOException ex) {
						System.out.println("통신 실패 = " + ex.getMessage());
						SwingUtilities.invokeLater(() -> {
							if (frame.getContentPane() instanceof GameRoomPanel gameRoom
							        && gameRoom.isLeaveRoomPending()) {
							    gameRoom.showLeaveRoomFailure("서버 통신에 실패해 방을 나가지 못했습니다.");
							} else {
							    JOptionPane.showMessageDialog(frame, "서버 통신에 실패했습니다.");
							}
						});
					}
				}).start();
			});

			JLabel illustration = new JLabel("", JLabel.CENTER);
			JLabel headerTitle = new JLabel("낙서한판  |  로그인");
			headerTitle.setFont(headerTitle.getFont().deriveFont(Font.BOLD, 22f));
			headerTitle.setForeground(new Color(0x163959));

			URL imageUrl = ClientMain.class.getResource("/images/login-sketchbook.png");
			if (imageUrl != null) {
			    Image image = new ImageIcon(imageUrl).getImage();
			    illustration.setIcon(new ImageIcon(image.getScaledInstance(275, 275, Image.SCALE_SMOOTH)));
			    headerTitle.setIcon(new ImageIcon(image.getScaledInstance(38, 38, Image.SCALE_SMOOTH)));
			    headerTitle.setIconTextGap(10);
			}

			JPanel header = new JPanel(new BorderLayout());
			header.setBackground(new Color(0xD4ECFF));
			header.setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 18));
			header.add(headerTitle, BorderLayout.WEST);
			header.add(audio.createMuteButton(), BorderLayout.EAST);

			JLabel title = new JLabel("로그인");
			title.setFont(title.getFont().deriveFont(Font.BOLD, 27f));
			title.setForeground(new Color(0x163959));

			connectButton.setUI(new javax.swing.plaf.basic.BasicButtonUI());
			connectButton.setOpaque(true);
			connectButton.setBackground(new Color(0x155A9F));
			connectButton.setForeground(Color.WHITE);
			connectButton.setFont(connectButton.getFont().deriveFont(Font.BOLD, 15f));
			connectButton.setPreferredSize(new Dimension(250, 40));

			JPanel formCard = new JPanel(new BorderLayout(0, 14));
			formCard.setOpaque(false);
			formCard.add(title, BorderLayout.NORTH);
			formCard.add(panel, BorderLayout.CENTER);
			formCard.add(connectButton, BorderLayout.SOUTH);

			JPanel formSide = new JPanel(new GridBagLayout());
			formSide.setOpaque(false);
			formSide.add(formCard);

			JPanel loginCard = new JPanel(new GridLayout(1, 2, 16, 0));
			loginCard.setBackground(Color.WHITE);
			loginCard.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
			loginCard.add(illustration);
			loginCard.add(formSide);

			JPanel body = new JPanel(new BorderLayout());
			body.setBackground(new Color(0xE7F5FF));
			body.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
			body.add(loginCard, BorderLayout.CENTER);

			JPanel loginScreen = new JPanel(new BorderLayout());
			loginScreen.add(header, BorderLayout.NORTH);
			loginScreen.add(body, BorderLayout.CENTER);
			frame.setContentPane(loginScreen);

			frame.setVisible(true);
			audio.playLobbyMusic();
		});
	}
}
