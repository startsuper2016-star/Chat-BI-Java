package com.glory.data.ai.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class PromptTemplateService {

    private final Map<String, String> templateCache = new ConcurrentHashMap<>();

    /**
     * 加载提示词模板
     */
    public String loadTemplate(String templateName) {
        return templateCache.computeIfAbsent(templateName, name -> {
            try {
                ClassPathResource resource = new ClassPathResource("prompts/" + name + ".txt");
                InputStream inputStream = resource.getInputStream();
                return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                log.error("加载提示词模板失败: {}", name, e);
                return "";
            }
        });
    }

    /**
     * 渲染模板（替换变量）
     */
    public String renderTemplate(String template, Map<String, String> variables) {
        String result = template;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    /**
     * 加载并渲染模板
     */
    public String loadAndRender(String templateName, Map<String, String> variables) {
        String template = loadTemplate(templateName);
        return renderTemplate(template, variables);
    }

    /**
     * 清除缓存（用于热更新）
     */
    public void clearCache() {
        templateCache.clear();
    }

    /**
     * 重新加载指定模板
     */
    public void reloadTemplate(String templateName) {
        templateCache.remove(templateName);
    }
}
