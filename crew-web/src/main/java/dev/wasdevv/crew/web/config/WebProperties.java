package dev.wasdevv.crew.web.config;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("crew.web")
public record WebProperties(
        @DefaultValue("America/Sao_Paulo") ZoneId timeZone,
        @DefaultValue Login login,
        @DefaultValue Stream stream) {

    public record Login(
            @DefaultValue("5") int maxPerAccount,
            @DefaultValue("30") int maxPerAddress,
            @DefaultValue("15m") Duration window,
            @DefaultValue("10000") int maxTracked) {}

    public record Stream(
            @DefaultValue("200") int maxConnections,
            @DefaultValue("8") int maxPerUser,
            @DefaultValue("15s") Duration heartbeat,
            @DefaultValue("15m") Duration lifetime) {}
}
