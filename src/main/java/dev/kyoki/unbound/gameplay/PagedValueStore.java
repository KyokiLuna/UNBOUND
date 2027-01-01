package dev.kyoki.unbound.gameplay;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.zip.CRC32C;

/** Durable continuation pages. A value has no total byte count, array length, page number or page-count limit. */
public final class PagedValueStore {
    public static final int PAGE_BYTES=8192;
    private static final int MAGIC=0x55565032;
    private final Path directory;
    @FunctionalInterface public interface Writer { void write(DataOutputStream output)throws IOException; }
    private record Page(UUID next,byte[] bytes) { }
    public PagedValueStore(Path directory){this.directory=directory;}

    /** The caller may publish this reference only after this method returns: all pages are already durable. */
    public UUID write(Writer writer)throws IOException {
        Files.createDirectories(directory);
        UUID root=unused();
        try(var output=new DataOutputStream(new PageOutput(root))){writer.write(output);}
        return root;
    }

    public InputStream open(UUID root)throws IOException { return new PageInput(root); }

    /** Single-owner scratch pages. Wire IDs must never address files in the parent store. */
    public TemporaryPages temporaryPages() throws IOException {
        Files.createDirectories(directory);
        return new TemporaryPages(Files.createTempDirectory(directory, "receive-"));
    }

    public static final class TemporaryPages implements AutoCloseable {
        private final PagedValueStore scratch;

        private TemporaryPages(Path path) { scratch = new PagedValueStore(path); }

        public void append(UUID id, UUID next, byte[] bytes) throws IOException {
            if (bytes.length > PAGE_BYTES || bytes.length == 0 && next != null)
                throw new IOException("Invalid temporary coordinate continuation");
            // Only this worker opens the chain, after all writes close. No durable publication.
            writeRecord(scratch.file(id), next, bytes, bytes.length);
        }

        public InputStream open(UUID root) throws IOException { return scratch.open(root); }

        @Override public void close() throws IOException {
            // A cancelled or damaged transfer can have unreadable or missing links.
            // Enumerate only its own files, without reading or trusting the chain.
            try (var files = Files.newDirectoryStream(scratch.directory, "*.page")) {
                for (var file : files) Files.delete(file);
            }
            Files.delete(scratch.directory);
        }
    }

    /** Receives one bounded continuation frame; consumers open the root only after the terminal frame arrives. */
    public void putPage(UUID id,UUID next,byte[] bytes)throws IOException {
        if(bytes.length>PAGE_BYTES||bytes.length==0&&next!=null)throw new IOException("Invalid coordinate continuation frame");
        Files.createDirectories(directory);writePage(id,next,bytes,bytes.length);
    }
    /** Deletes a temporary received chain, including a prefix cancelled before its next page arrived. */
    public void discard(UUID root)throws IOException {
        UUID current=root;
        while(current!=null&&Files.exists(file(current))){Page page=readPage(current);Files.delete(file(current));current=page.next();}
    }

    private UUID unused() {
        UUID id;
        do{id=UUID.randomUUID();}while(Files.exists(file(id)));
        return id;
    }
    private Path file(UUID id){return directory.resolve(id+".page");}
    private static int checksum(UUID next,byte[] bytes,int length) {
        CRC32C crc=new CRC32C();
        ByteBuffer metadata=ByteBuffer.allocate(21);metadata.put((byte)(next==null?0:1));
        if(next!=null)metadata.putLong(next.getMostSignificantBits()).putLong(next.getLeastSignificantBits());
        metadata.putInt(length);crc.update(metadata.array(),0,metadata.position());crc.update(bytes,0,length);return(int)crc.getValue();
    }

    private void writePage(UUID id,UUID next,byte[] bytes,int length)throws IOException {
        Path target=file(id),temporary=directory.resolve(id+".tmp");
        // A random token is a locator, never a claim that colliding coordinates are identical.
        if(Files.exists(target))throw new IOException("Coordinate page identity collision");
        writeRecord(temporary, next, bytes, length);
        try(var channel=FileChannel.open(temporary,StandardOpenOption.WRITE)){channel.force(true);}
        try{Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE);}
        catch(AtomicMoveNotSupportedException unsupported){Files.move(temporary,target);}
        try(var channel=FileChannel.open(directory,StandardOpenOption.READ)){channel.force(true);}
        catch(UnsupportedOperationException unsupported){/* Atomic page publication still applies. */}
    }

    private static void writeRecord(Path path, UUID next, byte[] bytes, int length) throws IOException {
        try(var stream=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW);var output=new DataOutputStream(stream)) {
            output.writeInt(MAGIC);output.writeBoolean(next!=null);
            if(next!=null){output.writeLong(next.getMostSignificantBits());output.writeLong(next.getLeastSignificantBits());}
            output.writeInt(length);output.write(bytes,0,length);output.writeInt(checksum(next,bytes,length));
        }
    }

    private Page readPage(UUID id)throws IOException {
        try(var input=new DataInputStream(Files.newInputStream(file(id)))) {
            if(input.readInt()!=MAGIC)throw new IOException("Invalid coordinate page format");
            int flag=input.readUnsignedByte();if(flag>1)throw new IOException("Invalid coordinate continuation flag");
            UUID next=flag==0?null:new UUID(input.readLong(),input.readLong());
            int length=input.readInt();
            if(length<0||length>PAGE_BYTES||length==0&&next!=null)throw new IOException("Invalid coordinate page length");
            byte[] bytes=input.readNBytes(length);
            if(bytes.length!=length||input.readInt()!=checksum(next,bytes,length)||input.read()!=-1)throw new IOException("Coordinate page integrity failure");
            return new Page(next,bytes);
        }
    }

    private final class PageOutput extends OutputStream {
        private UUID current;
        private final byte[] bytes=new byte[PAGE_BYTES];
        private int used;
        private boolean closed;
        PageOutput(UUID root){current=root;}
        @Override public void write(int value)throws IOException {
            if(closed)throw new IOException("Coordinate page stream is closed");
            if(used==bytes.length)advance();bytes[used++]=(byte)value;
        }
        @Override public void write(byte[] source,int offset,int length)throws IOException {
            java.util.Objects.checkFromIndexSize(offset,length,source.length);
            while(length>0){if(closed)throw new IOException("Coordinate page stream is closed");if(used==bytes.length)advance();int copy=Math.min(length,bytes.length-used);System.arraycopy(source,offset,bytes,used,copy);used+=copy;offset+=copy;length-=copy;}
        }
        private void advance()throws IOException {
            UUID next=unused();writePage(current,next,bytes,used);current=next;used=0;
        }
        @Override public void close()throws IOException {
            if(closed)return;closed=true;writePage(current,null,bytes,used);
        }
    }

    private final class PageInput extends InputStream {
        private Page page;
        private int offset;
        private UUID fast;
        private boolean closed;
        PageInput(UUID root)throws IOException {
            page = readPage(root);
            // Both walkers start at the root. Its verified link supplies their shared first step.
            fast = next(page.next());
            checkCycle();
        }
        private UUID next(UUID id)throws IOException{return id==null?null:readPage(id).next();}
        private void checkCycle()throws IOException {
            // On the kth page the slow walker is exactly its successor, and fast has taken 2k steps.
            if (fast != null && fast.equals(page.next())) throw new IOException("Coordinate page continuation cycle");
        }
        private boolean availablePage()throws IOException {
            if(closed)throw new IOException("Coordinate page stream is closed");
            while (offset == page.bytes().length) {
                if (page.next() == null) return false;
                try {
                    page = readPage(page.next());
                    fast = next(next(fast));
                    checkCycle();
                    offset = 0;
                } catch (IOException failure) {
                    // The cursors may have advanced independently. Never expose unchecked bytes on retry.
                    closed = true;
                    throw failure;
                }
            }
            return true;
        }
        @Override public int read()throws IOException{return availablePage()?page.bytes()[offset++]&255:-1;}
        @Override public int read(byte[] target,int start,int length)throws IOException {
            java.util.Objects.checkFromIndexSize(start,length,target.length);if(length==0)return 0;if(!availablePage())return-1;
            int count=Math.min(length,page.bytes().length-offset);System.arraycopy(page.bytes(),offset,target,start,count);offset+=count;return count;
        }
        @Override public void close(){closed=true;}
    }
}
