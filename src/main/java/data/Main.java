package data;

import java.nio.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.sql.*;
import java.util.zip.CRC32C;

public class Main {
    static final int WINDOW=8<<20;
    static final long MAX=10_000_000_000L;
    public record Stats(long count,long sum,long min,long max){
        Stats combine(Stats b){return new Stats(Math.addExact(count,b.count),Math.addExact(sum,b.sum),
            Math.min(min,b.min),Math.max(max,b.max));}
    }
    static final class Table implements AutoCloseable {
        final ByteBuffer bytes;
        final int mask;
        final Path scratch;
        final List<Path> runs=new ArrayList<>();
        int used;
        Table(int slots,Path scratch){
            if(slots<16||slots>1048576||Integer.bitCount(slots)!=1)throw new IllegalArgumentException("Expected power-of-two slots 16..1048576");
            bytes=ByteBuffer.allocateDirect(slots*40).order(ByteOrder.nativeOrder());mask=slots-1;this.scratch=scratch;
        }
        void add(int key,long value)throws IOException{
            if(key<0)throw new IllegalArgumentException("Negative key");
            int slot=(key*0x9e3779b9)&mask;
            while(bytes.getLong(slot*40+8)!=0&&bytes.getInt(slot*40)!=key)slot=(slot+1)&mask;
            int pos=slot*40;
            long n=bytes.getLong(pos+8);
            if(n==0){
                used++;bytes.putInt(pos,key);bytes.putLong(pos+16,value);
                bytes.putLong(pos+24,value);bytes.putLong(pos+32,value);
            }else{
                bytes.putLong(pos+16,Math.addExact(value,bytes.getLong(pos+16)));
                bytes.putLong(pos+24,Math.min(value,bytes.getLong(pos+24)));
                bytes.putLong(pos+32,Math.max(value,bytes.getLong(pos+32)));
            }
            bytes.putLong(pos+8,Math.incrementExact(n));
            if(used*4>=3*(mask+1))spill();
        }
        void collect(Map<Integer,Stats> out){
            for(int p=0;p<bytes.capacity();p+=40){
                long n=bytes.getLong(p+8);
                if(n>0)out.merge(bytes.getInt(p),new Stats(n,bytes.getLong(p+16),bytes.getLong(p+24),bytes.getLong(p+32)),Stats::combine);
            }
        }
        // One exclusively owned stream per worker. Bound each checksummed frame
        // regardless of key cardinality, with no secondary heap map or file per flush.
        private static final int MAGIC=0x47525031, HEADER=16, WIDTH=36, TRAILER=4;
        private FileChannel writer;
        private ByteBuffer frame;
        private final CRC32C crc=new CRC32C();
        private long frames, length;

        void spill() throws IOException {
            if (used==0) return;
            if (writer==null) {
                Path path=Files.createTempFile(scratch,"groups-",".bin");
                runs.add(path);
                writer=FileChannel.open(path,StandardOpenOption.WRITE);
                frame=ByteBuffer.allocate(HEADER + Math.min(mask+1,1024)*WIDTH + TRAILER);
            }
            frame.clear().position(HEADER);
            for(int p=0;p<bytes.capacity();p+=40){
                long n=bytes.getLong(p+8);
                if(n==0)continue;
                frame.putInt(bytes.getInt(p)).putLong(n).putLong(bytes.getLong(p+16))
                     .putLong(bytes.getLong(p+24)).putLong(bytes.getLong(p+32));
                if(frame.remaining()<=TRAILER)flushFrame();
                bytes.putLong(p+8,0);
            }
            if(frame.position()>HEADER)flushFrame();
            used=0;
        }

        private void flushFrame() throws IOException {
            int size=frame.position();
            frame.putInt(0,MAGIC).putLong(4,frames).putInt(12,(size-HEADER)/WIDTH);
            crc.reset();
            crc.update(frame.array(),0,size);
            frame.putInt((int)crc.getValue()).flip();
            while(frame.hasRemaining())writer.write(frame);
            length=Math.addExact(length,size+TRAILER);
            frames++;
            frame.clear().position(HEADER);
        }

        @Override public void close() throws IOException {
            if (writer!=null) writer.close();
        }

        void merge(Map<Integer,Stats> out)throws IOException{
            close();
            if(!runs.isEmpty())try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(runs.get(0))))){
                if(Files.size(runs.get(0))!=length)throw new IOException("Invalid spill length");
                for(long i=0;i<frames;i++){
                    frame.clear();
                    in.readFully(frame.array(),0,HEADER);
                    if(frame.getInt()!=MAGIC || frame.getLong()!=i)throw new IOException("Invalid spill header");
                    int n=frame.getInt();
                    if(n<1 || n>(frame.capacity()-HEADER-TRAILER)/WIDTH)throw new IOException("Invalid spill count");
                    in.readFully(frame.array(),HEADER,n*WIDTH);
                    crc.reset();
                    crc.update(frame.array(),0,HEADER+n*WIDTH);
                    if((int)crc.getValue()!=in.readInt())throw new IOException("Spill checksum mismatch at frame "+i);
                    for(int j=0;j<n;j++){
                        int key=frame.getInt();
                        var stats=new Stats(frame.getLong(),frame.getLong(),frame.getLong(),frame.getLong());
                        if(key<0 || stats.count<=0 || stats.min>stats.max)throw new IOException("Invalid spill entry");
                        out.merge(key,stats,Stats::combine);
                    }
                }
                if(in.read()!=-1)throw new IOException("Trailing spill data");
            }
            collect(out);
        }
    }

    static void window(FileChannel file,long offset,Table out)throws IOException{
        long from=Math.max(0,offset-1),end=Math.min(offset+WINDOW,file.size());
        var b=file.map(FileChannel.MapMode.READ_ONLY,from,Math.min(file.size(),end+64)-from);
        if(offset!=0)while(b.hasRemaining()&&b.get()!='\n'){}
        while(b.hasRemaining()&&b.position()+from<end){
            int begin=b.position(),key=0;
            long parsed;
            try {
                while(b.hasRemaining()&&digit(b.get(b.position())))key=Math.addExact(Math.multiplyExact(key,10),b.get()-48);
                if(b.position()==begin||!b.hasRemaining()||b.get()!=',')throw new IOException("Invalid key at byte "+(begin+from));
                boolean negative=b.hasRemaining()&&b.get(b.position())=='-';
                if(negative)b.get();
                // Accumulate negatively: Long.MIN_VALUE has no positive counterpart.
                int digits=b.position();
                long value=0;
                while(b.hasRemaining()&&digit(b.get(b.position())))value=Math.subtractExact(Math.multiplyExact(value,10),b.get()-48);
                if(b.position()==digits||b.position()-begin>60)throw new IOException("Invalid value at byte "+(begin+from));
                parsed=negative?value:Math.negateExact(value);
            } catch(ArithmeticException overflow) {
                throw new IOException("Integer overflow at byte "+(begin+from),overflow);
            }
            if(b.hasRemaining()){
                if(b.get(b.position())=='\r')b.get();
                if(!b.hasRemaining()||b.get()!='\n')throw new IOException("Invalid record terminator at byte "+(begin+from));
            }
            out.add(key,parsed);
        }
    }
    static boolean digit(byte c){return c>=48&&c<=57;}
    static String quote(Path path){return "'"+path.toAbsolutePath().toString().replace("'","''")+"'";}
    static boolean parquet(Path file){return file.toString().toLowerCase(Locale.ROOT).endsWith(".parquet");}
    static void validateTypes(ResultSet rows) throws SQLException, IOException {
        var metadata=rows.getMetaData();
        if(!"INTEGER".equalsIgnoreCase(metadata.getColumnTypeName(1)) ||
           !"BIGINT".equalsIgnoreCase(metadata.getColumnTypeName(2)))
            throw new IOException("Parquet requires k INTEGER and v BIGINT");
    }
    static String source(Path file){return parquet(file)?"read_parquet("+quote(file)+")":
        "read_csv("+quote(file)+",header=false,columns={'k':'INTEGER','v':'BIGINT'})";}
    static Connection connection(int workers)throws SQLException{
        var c=DriverManager.getConnection("jdbc:duckdb:");
        try(var s=c.createStatement()){s.execute("SET threads="+workers);}
        return c;
    }
    static SortedMap<Integer,Stats> aggregate(Path file,int threads,int slots,Path scratch)throws Exception{
        if(threads<1||threads>32||Files.size(file)>MAX)throw new IllegalArgumentException("Invalid worker count or file size");
        var result=new TreeMap<Integer,Stats>();
        if(parquet(file)){
            var pool=Executors.newFixedThreadPool(threads);
            var tables=new ArrayList<Table>();
            var futures=new ArrayList<Future<Void>>();
            for(int i=0;i<threads;i++){tables.add(new Table(slots,scratch));futures.add(null);}
            try(var c=connection(threads);var s=c.createStatement();var rows=s.executeQuery("SELECT k,v FROM "+source(file))){
                validateTypes(rows);
                int lane=0;
                for(;;){
                    var keys=new int[8192];var values=new long[8192];int size=0;
                    while(size<keys.length&&rows.next()){
                        keys[size]=rows.getInt(1);if(rows.wasNull())throw new IOException("Null key");
                        values[size]=rows.getLong(2);if(rows.wasNull())throw new IOException("Null value");
                        size++;
                    }
                    if(size==0)break;
                    if(futures.get(lane)!=null)futures.get(lane).get();
                    var table=tables.get(lane);int count=size;
                    futures.set(lane,pool.submit(()->{
                        for(int i=0;i<count;i++)table.add(keys[i],values[i]);
                        return null;
                    }));
                    lane=(lane+1)%threads;
                }
                for(var f:futures)if(f!=null)f.get();
                for(var table:tables)table.merge(result);
             }finally{
                pool.shutdown();
                try {
                    if(!pool.awaitTermination(30,TimeUnit.SECONDS))pool.shutdownNow();
                } finally {
                    for(var table:tables)table.close();
                }
            }
        }else{
            var pool=Executors.newFixedThreadPool(threads);
            try(var channel=FileChannel.open(file)){
                var tasks=new ArrayList<Callable<Table>>();
                for(int i=0;i<threads;i++){
                    long start=(long)i*WINDOW;
                    tasks.add(()->{
                        try(var table=new Table(slots,scratch)){
                            for(long pos=start;pos<channel.size();pos+=(long)threads*WINDOW)window(channel,pos,table);
                            return table;
                        }
                    });
                }
                for(var task:pool.invokeAll(tasks))task.get().merge(result);
            }finally{pool.shutdown();}
        }
        return result;
    }
    static SortedMap<Integer,Stats> baseline(Path file,int threads)throws Exception{
        if(threads<1||threads>32||Files.size(file)>MAX)throw new IllegalArgumentException("Invalid worker count or file size");
        var result=new TreeMap<Integer,Stats>();
        try(var c=connection(threads);var s=c.createStatement()){
            if(parquet(file))try(var columns=s.executeQuery("SELECT k,v FROM "+source(file)+" LIMIT 0")){
                validateTypes(columns);
            }
            try(var r=s.executeQuery("SELECT k,count(*),sum(v),min(v),max(v),count(v) FROM "+source(file)+" GROUP BY k")){
                while(r.next()){
                    int key=r.getInt(1);
                    if(r.wasNull()||key<0||r.getLong(2)!=r.getLong(6))throw new IOException("Invalid key or null value");
                    result.put(key,new Stats(r.getLong(2),r.getBigDecimal(3).longValueExact(),r.getLong(4),r.getLong(5)));
                }
            }
        }
        return result;
    }
    static void generate(Path file,long rows)throws Exception{
        if(rows<1||rows>MAX/20)throw new IllegalArgumentException("Rows must be 1..500000000");
        if(Files.exists(file))throw new FileAlreadyExistsException(file.toString());
        if(parquet(file)){
            try(var c=connection(4);var s=c.createStatement()){
                s.execute("COPY (SELECT (i%4096)::INTEGER k, ((i*37)%100001-50000)::BIGINT v FROM range("+rows+") t(i)) TO "+quote(file)+" (FORMAT PARQUET)");
            }
        }else try(var out=Files.newBufferedWriter(file,StandardOpenOption.CREATE_NEW)){
            for(long i=0;i<rows;i++)out.write((i%4096)+","+((i*37)%100001-50000)+"\n");
        }
    }
    static void fixed(Path file,long rows)throws Exception{
        if(rows<1||rows>MAX/20)throw new IllegalArgumentException();
        try(var out=new BufferedOutputStream(Files.newOutputStream(file,StandardOpenOption.CREATE_NEW),1<<20)){
            byte[] line=new byte[20];line[7]=44;line[19]=10;
            for(long i=0;i<rows;i++){
                long k=i%4096,v=(i*37)%100001-50000;
                for(int p=6;p>=0;p--){line[p]=(byte)(48+k%10);k/=10;}
                line[8]=(byte)(v<0?45:48);v=Math.abs(v);
                for(int p=18;p>8;p--){line[p]=(byte)(48+v%10);v/=10;}
                out.write(line);
            }
        }
    }
    public static void main(String[] args)throws Exception{
        int status=Cli.run(args);
        if(status!=0)System.exit(status);
    }
}

