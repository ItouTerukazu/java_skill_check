package jp.automation.javaskill;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** File-system adapter: bounded regular-file JSON reads with strict UTF-8. */
public final class LocalJsonInput implements JsonInput {
    @Override
    public Object read(Path file, int maximumBytes) throws IOException {
        JsonValues.require(maximumBytes > 0 && maximumBytes < Integer.MAX_VALUE, "invalid input limit");
        if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw JsonValues.invalid("input must be a regular file: " + file);
        }
        if (Files.size(file) > maximumBytes) throw JsonValues.invalid("JSON file is too large");
        // Enforce the limit during the read, not just against earlier file metadata.
        byte[] bytes;
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = stream.readNBytes(maximumBytes + 1);
        }
        if (bytes.length > maximumBytes) throw JsonValues.invalid("JSON file exceeds maximum length");
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            return Json.parse(text);
        } catch (CharacterCodingException exception) {
            throw JsonValues.invalid("input must be UTF-8 encoded JSON");
        }
    }
}
