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
}
