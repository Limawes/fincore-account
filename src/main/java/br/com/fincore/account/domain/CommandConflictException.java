package br.com.fincore.account.domain;

import java.util.UUID;

public class CommandConflictException extends RuntimeException {
    private final UUID commandId;

    public CommandConflictException(UUID commandId) {
        super("Command ID reused with a different payload");
        this.commandId = commandId;
    }

    public UUID getCommandId() {
        return commandId;
    }
}
