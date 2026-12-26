package dev.wasdevv.crew.infrastructure.prompt;

public class PromptConfigurationException extends RuntimeException {

    public PromptConfigurationException(String location, String problem) {
        super(location + ": " + problem);
    }

    public PromptConfigurationException(String location, String problem, Throwable cause) {
        super(location + ": " + problem, cause);
    }
}
