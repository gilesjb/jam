import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.net.URISyntaxException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FileTest {

    File file;
    Serializable fileState;

    @BeforeEach
    void test() throws URISyntaxException {
        file = new File(getClass().getClassLoader().getResource("file.txt").toURI());
        fileState = file.currentState();
    }

    @Test
    public void testCurrent() {
        assertFalse(file.modifiedSince(fileState));
    }

    @Test
    public void testSerializable() throws IOException {
        try (ByteArrayOutputStream tmp = new ByteArrayOutputStream()) {
            try (ObjectOutputStream out = new ObjectOutputStream(tmp)) {
                out.writeObject(file);
            }
        }
    }

    @Test
    public void testEquals() {
        assertEquals(new File(file.getPath()), file);
        assertNotEquals(new File("other.txt"), file);
        assertNotEquals(file, new java.io.File(file.getPath()));
        assertNotEquals(file, file.getPath());
        assertFalse(file.equals(null));
        assertNotEquals(file, Fileset.of(file));
        assertEquals(Fileset.of(file), Fileset.of(new File(file.getPath())));
        assertFalse(Fileset.of(file).equals(null));
        assertNotEquals(Fileset.of(file), file);
    }
}
