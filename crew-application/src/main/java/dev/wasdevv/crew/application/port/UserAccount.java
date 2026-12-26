package dev.wasdevv.crew.application.port;

import java.util.UUID;

public record UserAccount(UUID id, String email, String passwordHash) {}
