package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;
import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PagedValueStoreTest {
    @TempDir Path directory;
    @Test void valueBeyondOldOneMiBFieldLimitStreamsAcrossDurableReopen()throws Exception {
        int count=(1<<20)+197;
        var store=new PagedValueStore(directory);
        var root=store.write(output->{for(int i=0;i<count;i++)output.writeByte(i*31);});
        try(var input=new PagedValueStore(directory).open(root)){
            for(int i=0;i<count;i++)assertEquals((i*31)&255,input.read());
            assertEquals(-1,input.read());
        }
        try(var files=Files.list(directory)){assertTrue(files.allMatch(p->{try{return Files.size(p)<=PagedValueStore.PAGE_BYTES+29;}catch(Exception error){throw new AssertionError(error);}}));}
    }
    @Test void changedOrTruncatedContinuationFailsInsteadOfReturningAnotherValue()throws Exception {
        var store=new PagedValueStore(directory);
        var root=store.write(output->output.writeInt(42));
        Path file=directory.resolve(root+".page");byte[] bytes=Files.readAllBytes(file);bytes[bytes.length-1]^=1;Files.write(file,bytes);
        assertThrows(java.io.IOException.class,()->store.open(root));
    }
    @Test void referenceIsNotPublishedWhenWriterFails() {
        var store=new PagedValueStore(directory);
        assertThrows(java.io.IOException.class,()->store.write(output->{output.write(new byte[PagedValueStore.PAGE_BYTES+1]);throw new java.io.IOException("injected descriptor failure");}));
    }

    @Test void cycleDetectionStopsAtTheSamePageAndCannotBeBypassedByRetrying() throws Exception {
        var store = new PagedValueStore(directory);
        // A stem followed by a ring. Every link and every checksum is individually valid.
        for (int stem : new int[]{0, 1, 2, 5, 13}) for (int ring : new int[]{1, 2, 3, 7}) {
            var nodes = new java.util.UUID[stem + ring];
            for (int i = 0; i < nodes.length; i++) nodes[i] = java.util.UUID.randomUUID();
            try (var pages = store.temporaryPages()) {
                for (int i = 0; i < nodes.length; i++)
                    pages.append(nodes[i], nodes[i + 1 == nodes.length ? stem : i + 1], new byte[]{(byte)i});
                // After k steps the two walkers meet iff k >= stem and k is a multiple of ring.
                int meeting = Math.max(1, (stem + ring - 1) / ring) * ring;
                if (meeting == 1) {
                    assertThrows(java.io.IOException.class, () -> pages.open(nodes[0]));
                    continue;
                }
                try (var input = pages.open(nodes[0])) {
                    for (int i = 0; i < meeting - 1; i++) assertEquals(i, input.read());
                    var failure = assertThrows(java.io.IOException.class, input::read);
                    assertTrue(failure.getMessage().contains("cycle"));
                    assertThrows(java.io.IOException.class, input::read, "retry exposed a page of a cyclic value");
                    assertThrows(java.io.IOException.class, () -> input.read(new byte[8]));
                }
            }
        }
        try (var children = Files.list(directory)) { assertEquals(0, children.count()); }
    }

    @Test void failedLookaheadNeverReleasesTheUncheckedPageToABulkReader() throws Exception {
        var store = new PagedValueStore(directory);
        var a = java.util.UUID.randomUUID();
        var b = java.util.UUID.randomUUID();
        var c = java.util.UUID.randomUUID();
        var d = java.util.UUID.randomUUID();
        store.putPage(a, b, new byte[]{11});
        store.putPage(b, c, new byte[]{22});
        store.putPage(c, d, new byte[]{33});
        // The fourth page is missing. A fresh stream may recover after repair.
        try (var input = store.open(a)) {
            assertEquals(11, input.read());
            var target = new byte[]{99};
            assertThrows(java.io.IOException.class, () -> input.read(target));
            store.putPage(d, null, new byte[]{44});
            assertThrows(java.io.IOException.class, () -> input.read(target));
            assertEquals(99, target[0]);
        }
        try (var fresh = store.open(a)) {
            assertArrayEquals(new byte[]{11, 22, 33, 44}, fresh.readAllBytes());
        }
    }
}
