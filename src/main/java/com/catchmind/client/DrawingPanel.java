package com.catchmind.client;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.net.URL;
import java.util.Locale;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicToggleButtonUI;

public class DrawingPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final int CANVAS_WIDTH = 800;
	private static final int CANVAS_HEIGHT = 500;

	private enum PenColor {
		RED("빨강", Color.RED), ORANGE("주황", new Color(0xFFA500)), YELLOW("노랑", Color.YELLOW),
		GREEN("초록", new Color(0x008000)), BLUE("파랑", Color.BLUE), NAVY("남색", new Color(0x000080)),
		PURPLE("보라", new Color(0x800080)), WHITE("흰색", Color.WHITE), BLACK("검정", Color.BLACK);

		private final String label;
		private final Color color;

		PenColor(String label, Color color) {
			this.label = label;
			this.color = color;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	record Segment(Point from, Point to, Color color, int width) {
	}
	
	private final BufferedImage inkLayer =
	        new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
	private BufferedImage referenceImage;
	private Point previousPoint;
	private boolean drawingStroke;
	private Color penColor = Color.BLACK;
	private int penWidth = 2;
	private boolean eraserMode;
	private JPanel toolsPanel;
	private JComboBox<Integer> widthSelect;
	private boolean drawingAllowed;
	private Consumer<Segment> strokeAction;
	private Runnable clearAction;

	public DrawingPanel() {
		setBackground(Color.WHITE);

		MouseAdapter mouse = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent event) {
				if (drawingAllowed && SwingUtilities.isLeftMouseButton(event)) {
					previousPoint = toCanvasPoint(event.getPoint());
					drawingStroke = previousPoint != null;
				}
			}

			@Override
			public void mouseDragged(MouseEvent event) {
				if (!drawingStroke) {
					return;
				}

				Point currentPoint = toCanvasPoint(event.getPoint());

				if (previousPoint != null && currentPoint != null) {
					Color strokeColor = eraserMode ? Color.WHITE : penColor;
					int strokeWidth = eraserMode ? 16 : penWidth;
					strokeAction.accept(new Segment(previousPoint, currentPoint, strokeColor, strokeWidth));
				}

				// 그림판 밖에서는 이전 좌표를 비워, 안으로 돌아올 때 끊어진 구간이 직선으로 이어지지 않게 한다.
				previousPoint = currentPoint;
			}

			@Override
			public void mouseReleased(MouseEvent event) {
				if (SwingUtilities.isLeftMouseButton(event)) {
					drawingStroke = false;
					previousPoint = null;
				}
			}
		};

		addMouseListener(mouse);
		addMouseMotionListener(mouse);
	}

	private Rectangle2D getCanvasBounds() {
	    Insets insets = getInsets();
	    int width = Math.max(0, getWidth() - insets.left - insets.right);
	    int height = Math.max(0, getHeight() - insets.top - insets.bottom);
	    return new Rectangle2D.Double(insets.left, insets.top, width, height);
	}

	private Point toCanvasPoint(Point panelPoint) {
	    Rectangle2D bounds = getCanvasBounds();
	    if (!bounds.contains(panelPoint)) {
	        return null;
	    }

	    // 창 크기와 관계없이 서버와 공유하는 좌표 범위 x=0~799, y=0~499로 변환한다.
	    double width = Math.max(1.0, bounds.getWidth() - 1);
	    double height = Math.max(1.0, bounds.getHeight() - 1);
	    int x = (int) Math.round((panelPoint.x - bounds.getX()) * (CANVAS_WIDTH - 1) / width);
	    int y = (int) Math.round((panelPoint.y - bounds.getY()) * (CANVAS_HEIGHT - 1) / height);
	    return new Point(x, y);
	}

	@Override
	protected void paintComponent(Graphics graphics) {
	    super.paintComponent(graphics);

	    Rectangle2D bounds = getCanvasBounds();
	    if (bounds.isEmpty()) {
	        return;
	    }

	    Graphics2D canvas = (Graphics2D) graphics.create();
	    try {
	        canvas.clip(bounds);
	        canvas.translate(bounds.getX(), bounds.getY());

	        double scaleX = Math.max(1.0, bounds.getWidth() - 1) / (CANVAS_WIDTH - 1);
	        double scaleY = Math.max(1.0, bounds.getHeight() - 1) / (CANVAS_HEIGHT - 1);
	        canvas.scale(scaleX, scaleY);
	        canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
	                RenderingHints.VALUE_INTERPOLATION_BILINEAR);

	        // 참고 사진을 먼저 표시하고, 별도로 보관한 선을 그 위에 올려 사진을 숨겨도 선이 남게 한다.
	        if (referenceImage != null) {
	            canvas.setComposite(AlphaComposite.SrcOver.derive(0.30f));
	            canvas.drawImage(referenceImage, 0, 0, CANVAS_WIDTH, CANVAS_HEIGHT, null);
	            canvas.setComposite(AlphaComposite.SrcOver);
	        }

	        canvas.drawImage(inkLayer, 0, 0, null);
	    } finally {
	        canvas.dispose();
	    }
	}

	void setReferenceImage(BufferedImage image) {
	    referenceImage = image;
	    repaint();
	}

	void setDrawingAllowed(boolean drawingAllowed) {
		this.drawingAllowed = drawingAllowed && strokeAction != null && clearAction != null;
		drawingStroke = false;
		previousPoint = null;
		updateToolsEnabled();
	}

	void setDrawingActions(Consumer<Segment> strokeAction, Runnable clearAction) {
	    this.strokeAction = strokeAction;
	    this.clearAction = clearAction;
	}

	void addSegment(Segment segment) {
	    Graphics2D ink = inkLayer.createGraphics();
	    try {
	        ink.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
	                RenderingHints.VALUE_ANTIALIAS_ON);
	        // 서버 규약의 흰색 16px는 지우개다. 선 레이어만 투명하게 지워 아래 참고 사진이 보이게 한다.
	        if (segment.width() == 16 && Color.WHITE.equals(segment.color())) {
	            ink.setComposite(AlphaComposite.Clear);
	        } else {
	            ink.setColor(segment.color());
	        }

	        ink.setStroke(new BasicStroke(segment.width(),
	                BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	        Point from = segment.from();
	        Point to = segment.to();
	        ink.drawLine(from.x, from.y, to.x, to.y);
	    } finally {
	        ink.dispose();
	    }
	    repaint();
	}

	// 전체 지우기는 선 레이어만 비워 켜 둔 참고 사진을 유지한다.
	void clearSegments() {
	    Graphics2D ink = inkLayer.createGraphics();
	    try {
	        ink.setComposite(AlphaComposite.Clear);
	        ink.fillRect(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT);
	    } finally {
	        ink.dispose();
	    }
	    repaint();
	}

	public void clearDrawing() {
	    drawingStroke = false;
	    previousPoint = null;
	    clearSegments();
	}

	JPanel createToolsPanel() {
	    toolsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 5));
	    toolsPanel.setBackground(Color.WHITE);
	    toolsPanel.setBorder(BorderFactory.createCompoundBorder(
	            BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true),
	            BorderFactory.createEmptyBorder(0, 3, 0, 3)));

	    ButtonGroup selection = new ButtonGroup();
	    for (PenColor color : PenColor.values()) {
	        String file = "paint-" + color.name().toLowerCase(Locale.ROOT) + ".png";
	        JToggleButton paint = createToolButton(color.label, file);
	        selection.add(paint);
	        paint.setSelected(!eraserMode && penColor.equals(color.color));
	        paint.addActionListener(event -> {
	            penColor = color.color;
	            setEraserMode(false);
	        });
	        toolsPanel.add(paint);
	    }

	    JToggleButton eraser = createToolButton("지우개", "eraser.png");
	    selection.add(eraser);
	    eraser.setSelected(eraserMode);
	    eraser.addActionListener(event -> setEraserMode(true));
	    toolsPanel.add(eraser);

	    widthSelect = new JComboBox<>();
	    widthSelect.setPreferredSize(new Dimension(58, 32));
	    widthSelect.setToolTipText("선 굵기");
	    widthSelect.setRenderer(new DefaultListCellRenderer() {
	        @Override
	        public Component getListCellRendererComponent(JList<?> list, Object value,
	                int index, boolean selected, boolean focused) {
	            return super.getListCellRendererComponent(list,
	                    value == null ? "" : value + " px", index, selected, focused);
	        }
	    });
	    updateWidthOptions();
	    widthSelect.addActionListener(event -> {
	        if (!eraserMode && widthSelect.getSelectedItem() instanceof Integer width) {
	            penWidth = width;
	        }
	    });
	    toolsPanel.add(new JLabel("굵기"));
	    toolsPanel.add(widthSelect);

	    JButton clearButton = new JButton("전체 지우기");
	    clearButton.setUI(new BasicButtonUI());
	    clearButton.setPreferredSize(new Dimension(82, 32));
	    clearButton.setOpaque(true);
	    clearButton.setBackground(new Color(0xF4FAFF));
	    clearButton.setBorder(BorderFactory.createLineBorder(new Color(0xBFD8EC), 1, true));
	    clearButton.addActionListener(event -> {
	        if (drawingAllowed) {
	            clearAction.run();
	        }
	    });
	    toolsPanel.add(clearButton);

	    toolsPanel.addComponentListener(new ComponentAdapter() {
	        @Override
	        public void componentResized(ComponentEvent event) {
	            resizeToolButtons((JPanel) event.getComponent());
	        }
	    });
	    
	    updateToolsEnabled();
	    return toolsPanel;
	}

	private void setEraserMode(boolean enabled) {
	    if (eraserMode != enabled) {
	        eraserMode = enabled;
	        updateWidthOptions();
	    }
	}

	private void updateWidthOptions() {
	    Integer[] values = eraserMode ? new Integer[] {16} : new Integer[] {2, 4, 8};
	    DefaultComboBoxModel<Integer> model = new DefaultComboBoxModel<>(values);
	    model.setSelectedItem(eraserMode ? 16 : penWidth);
	    widthSelect.setModel(model);
	    widthSelect.setEnabled(drawingAllowed && !eraserMode);
	}

	private void updateToolsEnabled() {
	    if (toolsPanel == null) {
	        return;
	    }
	    for (Component tool : toolsPanel.getComponents()) {
	        tool.setEnabled(drawingAllowed);
	    }
	    widthSelect.setEnabled(drawingAllowed && !eraserMode);
	}

	private static JToggleButton createToolButton(String label, String file) {
	    JToggleButton button = new JToggleButton(label);
	    button.setUI(new BasicToggleButtonUI());
	    button.setPreferredSize(new Dimension(32, 32));
	    button.setOpaque(true);
	    button.setToolTipText(label);
	    button.getAccessibleContext().setAccessibleName(label);

	    URL url = DrawingPanel.class.getResource("/images/" + file);
	    if (url != null) {
	        Image image = new ImageIcon(url).getImage();
	        button.setIcon(createScaledToolIcon(button, image, 1f));

	        Icon faded = createScaledToolIcon(button, image, 0.45f);
	        button.setDisabledIcon(faded);
	        button.setDisabledSelectedIcon(faded);
	        button.setText(null);
	    }

	    button.addItemListener(event -> updateToolBorder(button));
	    button.addPropertyChangeListener("enabled", event -> updateToolBorder(button));
	    updateToolBorder(button);
	    return button;
	}
	
	private static void resizeToolButtons(JPanel panel) {
	    Insets insets = panel.getInsets();
	    FlowLayout layout = (FlowLayout) panel.getLayout();
	    int room = panel.getWidth() - insets.left - insets.right
	            - (panel.getComponentCount() + 1) * layout.getHgap();

	    int iconCount = 0;
	    for (Component tool : panel.getComponents()) {
	        if (tool instanceof JToggleButton) {
	            iconCount++;
	        } else {
	            room -= tool.getPreferredSize().width;
	        }
	    }
	    if (iconCount == 0) {
	        return;
	    }

	    // 굵기 선택과 전체 지우기 버튼의 너비를 먼저 확보하고 남은 공간을 아이콘 버튼에 나눈다.
	    int size = Math.clamp(room / iconCount, 28, 52);
	    boolean changed = false;
	    for (Component tool : panel.getComponents()) {
	        Dimension current = tool.getPreferredSize();
	        int width = tool instanceof JToggleButton ? size : current.width;
	        if ((tool instanceof JToggleButton || tool instanceof JButton || tool instanceof JComboBox<?>)
	                && (current.width != width || current.height != size)) {
	            tool.setPreferredSize(new Dimension(width, size));
	            changed = true;
	        }
	    }
	    if (changed) {
	        panel.revalidate();
	        panel.repaint();
	    }
	}

	private static Icon createScaledToolIcon(JToggleButton button, Image image, float opacity) {
	    return new Icon() {
	        @Override
	        public int getIconWidth() {
	            return button.getPreferredSize().width - 4;
	        }

	        @Override
	        public int getIconHeight() {
	            return getIconWidth();
	        }

	        @Override
	        public void paintIcon(Component component, Graphics graphics, int x, int y) {
	            Graphics2D g = (Graphics2D) graphics.create();
	            try {
	                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
	                        RenderingHints.VALUE_INTERPOLATION_BICUBIC);
	                g.setComposite(AlphaComposite.SrcOver.derive(opacity));
	                g.drawImage(image, x, y, getIconWidth(), getIconHeight(), component);
	            } finally {
	                g.dispose();
	            }
	        }
	    };
	}

	private static void updateToolBorder(JToggleButton button) {
	    boolean selected = button.isEnabled() && button.isSelected();
	    Color line = selected ? Color.BLACK : new Color(0xBFD8EC);
	    int thickness = selected ? 3 : 1;
	    int padding = 3 - thickness;
	    button.setBorder(BorderFactory.createCompoundBorder(
	            BorderFactory.createLineBorder(line, thickness, true),
	            BorderFactory.createEmptyBorder(padding, padding, padding, padding)));
	    button.setBackground(selected ? new Color(0xE4F3FF) : new Color(0xF4FAFF));
	}
}