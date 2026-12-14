package com.global.atm_blockchain.ledger;

import com.global.atm_blockchain.config.properties.LedgerProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** One line per checkpoint. The file must be on a disk that survives restarts. */
@Component
public class FileCheckpointStore implements CheckpointStore {

    private final Path file;

    public FileCheckpointStore(LedgerProperties properties) {
        this.file = Path.of(properties.checkpointFile()).toAbsolutePath();
    }

    @Override
    public synchronized List<Checkpoint> read() {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            List<Checkpoint> checkpoints = new ArrayList<>();
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    checkpoints.add(parse(line));
                }
            }
            return checkpoints;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        }
    }

    @Override
    public synchronized void append(Checkpoint checkpoint) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, checkpoint.seq() + " " + checkpoint.hash() + " " + checkpoint.at() + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write " + file, e);
        }
    }

    private Checkpoint parse(String line) {
        String[] parts = line.strip().split(" ");
        try {
            if (parts.length == 3) {
                return new Checkpoint(Long.parseLong(parts[0]), parts[1], Instant.parse(parts[2]));
            }
        } catch (NumberFormatException | DateTimeParseException notACheckpoint) {
            // reported below
        }
        throw new IllegalStateException("A line in " + file + " is not a checkpoint");
    }
}
