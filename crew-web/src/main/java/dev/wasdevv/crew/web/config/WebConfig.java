package dev.wasdevv.crew.web.config;

import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.web.live.EventStreams;
import dev.wasdevv.crew.web.view.Formats;
import dev.wasdevv.crew.web.view.Problems;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WebProperties.class)
public class WebConfig {

    @Bean
    Formats formats(WebProperties properties) {
        return new Formats(properties.timeZone());
    }

    @Bean
    Problems problems(MessageSource messages) {
        return new Problems(messages);
    }

    @Bean(destroyMethod = "close")
    EventStreams eventStreams(RunEvents events, WebProperties properties) {
        WebProperties.Stream stream = properties.stream();
        return new EventStreams(
                events,
                new EventStreams.Limits(
                        stream.maxConnections(), stream.maxPerUser(), stream.heartbeat(), stream.lifetime()));
    }
}
