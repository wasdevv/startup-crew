package dev.wasdevv.crew.web.config;

import dev.wasdevv.crew.infrastructure.prompt.FileAgentCatalogSource;
import dev.wasdevv.crew.infrastructure.prompt.TemplatePromptRenderer;
import java.nio.file.Path;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PromptsConfig.PromptsProperties.class)
public class PromptsConfig {

    @Bean
    FileAgentCatalogSource agentCatalogSource(PromptsProperties properties) {
        return properties.directory().isBlank()
                ? FileAgentCatalogSource.embedded()
                : FileAgentCatalogSource.directory(Path.of(properties.directory().strip()));
    }

    @Bean
    TemplatePromptRenderer promptRenderer(FileAgentCatalogSource source, ObjectProvider<Clock> clock) {
        return new TemplatePromptRenderer(source, clock.getIfUnique(Clock::systemDefaultZone));
    }

    @ConfigurationProperties("crew.prompts")
    public record PromptsProperties(@DefaultValue("") String directory) {}
}
