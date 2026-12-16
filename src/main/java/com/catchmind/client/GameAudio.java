package com.catchmind.client;

import java.awt.Image;
import java.awt.event.HierarchyEvent;
import java.io.IOException;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.UnsupportedAudioFileException;
import javax.swing.ImageIcon;
import javax.swing.JToggleButton;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicToggleButtonUI;

final class GameAudio implements AutoCloseable {
	private static final ImageIcon SOUND_ON_ICON = loadSoundIcon("sound-on.png");
	private static final ImageIcon SOUND_OFF_ICON = loadSoundIcon("sound-off.png");
    // 음원 파일을 열고 재생하는 작업을 한 스레드에서 순서대로 처리해 Swing 화면이 멈추지 않게 한다.
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "game-audio");
        thread.setDaemon(true);
        return thread;
    });

    private final Map<String, Clip> clips = new HashMap<>();
    private volatile boolean muted;
    private String backgroundFile;
    private Clip playingBackground;

    boolean isMuted() {
        return muted;
    }
    
    JToggleButton createMuteButton() {
        JToggleButton button = new JToggleButton();
        bindMuteButton(button);
        return button;
    }

    void bindMuteButton(JToggleButton button) {
    	if (SOUND_ON_ICON != null && SOUND_OFF_ICON != null) {
    	    styleMuteButton(button);
    	}
    	
        updateMuteButton(button);
        button.setEnabled(true);

        button.addActionListener(event -> {
            setMuted(button.isSelected());
            updateMuteButton(button);
        });

        // 대기실처럼 다시 표시되는 화면의 버튼도 마지막 음소거 상태를 반영한다.
        button.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                updateMuteButton(button);
            }
        });
    }

    private static void styleMuteButton(JToggleButton button) {
        button.setUI(new BasicToggleButtonUI() {
            @Override
            public void paint(Graphics g, JComponent component) {
                JToggleButton toggle = (JToggleButton) component;
                int size = Math.min(44, Math.min(toggle.getWidth(), toggle.getHeight()));
                int x = (toggle.getWidth() - size) / 2;
                int y = (toggle.getHeight() - size) / 2;

                Graphics2D shape = (Graphics2D) g.create();
                try {
                    shape.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                            RenderingHints.VALUE_ANTIALIAS_ON);

                    Color fill = new Color(0xF7FCFF);
                    if (toggle.getModel().isPressed()) {
                        fill = new Color(0xDFF1FF);
                    } else if (toggle.getModel().isRollover()) {
                        fill = new Color(0xEAF6FF);
                    }

                    shape.setColor(fill);
                    shape.fillRoundRect(x, y, size, size, 12, 12);
                    shape.setColor(new Color(toggle.hasFocus() ? 0x2F7DC3 : 0x9CC9ED));
                    shape.drawRoundRect(x, y, size - 1, size - 1, 12, 12);
                } finally {
                    shape.dispose();
                }

                super.paint(g, component);
            }
        });

        button.setPreferredSize(new Dimension(44, 44));
        button.setBorder(BorderFactory.createEmptyBorder());
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setRolloverEnabled(true);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }
    
    private void updateMuteButton(JToggleButton button) {
        boolean muted = isMuted();
        String label = muted ? "소리 꺼짐" : "소리 켜짐";
        ImageIcon icon = muted ? SOUND_OFF_ICON : SOUND_ON_ICON;

        button.setSelected(muted);
        button.setIcon(icon);
        button.setText(icon == null ? label : null);
        button.setToolTipText(label);
        button.getAccessibleContext().setAccessibleName(label);
    }

    private static ImageIcon loadSoundIcon(String name) {
        URL url = GameAudio.class.getResource("/images/" + name);
        if (url == null) {
            return null;
        }
        Image image = new ImageIcon(url).getImage();
        return new ImageIcon(image.getScaledInstance(34, 34, Image.SCALE_SMOOTH));
    }

    void setMuted(boolean muted) {
        this.muted = muted;
        submit(() -> {
            if (muted) {
                for (Clip clip : clips.values()) {
                    if (clip != null) {
                        clip.stop();
                    }
                }
                playingBackground = null;
            } else {
                updateBackground();
            }
        });
    }

    void playLobbyMusic() {
        selectBackground("bgm-lobby.wav");
    }

    void playGameMusic() {
        selectBackground("bgm-game.wav");
    }

    void playNotice() {
        playEffect("sfx-notice.wav");
    }

    void playCorrect() {
        playEffect("sfx-correct.wav");
    }

    private void selectBackground(String file) {
        submit(() -> {
            // 음소거 중에도 현재 화면의 배경음악을 기억해, 음소거를 풀면 해당 음악을 재생한다.
            backgroundFile = file;
            updateBackground();
        });
    }

    private void updateBackground() {
        if (muted || backgroundFile == null) {
            return;
        }

        Clip next = loadClip(backgroundFile);
        if (next == playingBackground) {
            return;
        }

        if (playingBackground != null) {
            playingBackground.stop();
        }

        playingBackground = next;
        if (next != null) {
            next.setFramePosition(0);
            next.loop(Clip.LOOP_CONTINUOUSLY);
        }
    }

    private void playEffect(String file) {
        if (muted) {
            return;
        }

        submit(() -> {
            if (muted) {
                return;
            }

            Clip clip = loadClip(file);
            if (clip != null) {
                clip.stop();
                clip.setFramePosition(0);
                clip.start();
            }
        });
    }

    private Clip loadClip(String file) {
        if (clips.containsKey(file)) {
            return clips.get(file);
        }

        URL resource = GameAudio.class.getResource("/sounds/" + file);
        Clip clip = null;

        if (resource == null) {
            System.err.println("음원을 찾을 수 없습니다. " + file);
        } else {
            try (var input = AudioSystem.getAudioInputStream(resource)) {
                clip = AudioSystem.getClip();
                clip.open(input);
                clips.put(file, clip);
                return clip;
            } catch (IOException | UnsupportedAudioFileException | LineUnavailableException
                    | IllegalArgumentException ex) {
                if (clip != null) {
                    clip.close();
                }
                System.err.println("음원을 열 수 없습니다. " + file + " (" + ex.getMessage() + ")");
            }
        }

        clips.put(file, null);
        return null;
    }

    private void submit(Runnable task) {
        if (!worker.isShutdown()) {
            worker.execute(task);
        }
    }

    @Override
    public void close() {
        submit(() -> {
            for (Clip clip : clips.values()) {
                if (clip != null) {
                    clip.close();
                }
            }
            clips.clear();
            playingBackground = null;
        });
        worker.shutdown();
    }
}