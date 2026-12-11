package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.application.ActiveAttentionEntry;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActiveAttentionQuery {

    List<ActiveAttentionEntry> list(Optional<UUID> officerScope);
}
