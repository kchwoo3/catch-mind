package com.catchmind.client;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;

import javax.swing.BorderFactory;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.LabelView;
import javax.swing.text.ParagraphView;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;

final class RoomChatPane extends JTextPane {
    private static final String ROW_BACKGROUND = "chatRowBackground";

    RoomChatPane() {
        setEditorKit(new StyledEditorKit() {
            @Override
            public ViewFactory getViewFactory() {
                ViewFactory fallback = super.getViewFactory();
                return element -> {
                    switch (element.getName()) {
                    case "content":
                        return new LabelView(element) {
                            @Override
                            // 공백 없는 긴 채팅이 채팅창의 최소 너비를 늘리지 않도록 가로 제약을 푼다.
                            public float getMinimumSpan(int axis) {
                                return axis == View.X_AXIS ? 0 : super.getMinimumSpan(axis);
                            }
                        };
                    case "paragraph":
                        return new ParagraphView(element) {
                            @Override
                            public void paint(Graphics graphics, Shape allocation) {
                                // 시스템 알림과 정답 메시지는 줄바꿈된 부분까지 한 문단으로 묶어 배경을 그린다.
                                Color background = (Color) getAttributes().getAttribute(ROW_BACKGROUND);
                                if (background != null) {
                                    Rectangle row = allocation.getBounds();
                                    Graphics2D g = (Graphics2D) graphics.create();
                                    try {
                                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                                                RenderingHints.VALUE_ANTIALIAS_ON);
                                        g.setColor(background);
                                        g.fillRoundRect(row.x, row.y + 2, row.width, row.height - 4, 9, 9);
                                    } finally {
                                        g.dispose();
                                    }
                                }
                                super.paint(graphics, allocation);
                            }
                        };
                    default:
                        return fallback.create(element);
                    }
                };
            }
        });

        setEditable(false);
        setBackground(Color.WHITE);
        setFont(getFont().deriveFont(13f));
        setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    void appendChat(String nickname, String body) {
        appendRow(nickname + "  ", body, new Color(0x163959), null);
    }

    void appendSystem(String body) {
        appendRow("", body, new Color(0x155A9F), new Color(0xE5F3FF));
    }

    void appendCorrect(String body) {
        appendRow("", body, new Color(0x185D3D), new Color(0xDFF7E7));
    }

    private void appendRow(String prefix, String body, Color foreground, Color background) {
        StyledDocument document = getStyledDocument();

        SimpleAttributeSet text = new SimpleAttributeSet();
        StyleConstants.setForeground(text, foreground);
        StyleConstants.setBold(text, background != null);

        SimpleAttributeSet emphasis = new SimpleAttributeSet(text);
        StyleConstants.setBold(emphasis, true);

        SimpleAttributeSet row = new SimpleAttributeSet();
        StyleConstants.setLeftIndent(row, 8);
        StyleConstants.setRightIndent(row, 8);
        StyleConstants.setSpaceAbove(row, 2);
        StyleConstants.setSpaceBelow(row, 3);
        if (background != null) {
            row.addAttribute(ROW_BACKGROUND, background);
        }

        try {
            if (document.getLength() > 0) {
                document.insertString(document.getLength(), "\n", null);
            }

            int start = document.getLength();
            document.insertString(start, prefix, emphasis);
            document.insertString(document.getLength(), body, text);
            document.setParagraphAttributes(start, document.getLength() - start, row, true);
            setCaretPosition(document.getLength());
        } catch (BadLocationException ex) {
            throw new IllegalStateException("채팅 내용을 표시할 수 없습니다.", ex);
        }
    }
}