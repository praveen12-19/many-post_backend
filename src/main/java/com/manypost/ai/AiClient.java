package com.manypost.ai;

import java.nio.file.Path;
import java.util.List;

public interface AiClient {

    String generateJson(String prompt, List<Path> imagePaths);

    default String generateJson(String prompt) {
        return generateJson(prompt, List.of());
    }
}
