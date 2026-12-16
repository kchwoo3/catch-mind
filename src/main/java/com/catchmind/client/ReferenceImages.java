package com.catchmind.client;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import javax.imageio.ImageIO;

final class ReferenceImages {
    private static final String ROOT = "/images/reference/";
    private static final Properties PATHS = loadPaths();

    private ReferenceImages() {
    }

    private static Properties loadPaths() {
        Properties paths = new Properties();
        try (InputStream input = ReferenceImages.class.getResourceAsStream(ROOT + "words.properties")) {
            if (input != null) {
                // words.properties에 적힌 한글 제시어를 UTF-8로 읽어 이미지 경로와 연결한다.
                paths.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            }
        } catch (IOException error) {
            System.err.println("참고 사진 목록 읽기 실패: " + error.getMessage());
        }
        return paths;
    }

    // 제시어에 해당하는 이미지가 없거나 읽을 수 없으면 호출 쪽에서 참고 사진 버튼을 숨긴다.
    static BufferedImage load(String word) {
        String path = PATHS.getProperty(word);
        if (path == null) {
            return null;
        }

        URL resource = ReferenceImages.class.getResource(ROOT + path);
        if (resource == null) {
            return null;
        }

        try {
            return ImageIO.read(resource);
        } catch (IOException error) {
            System.err.println("참고 사진 읽기 실패: " + path);
            return null;
        }
    }
}