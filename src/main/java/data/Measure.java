package data;

import java.nio.file.*;
import java.util.*;
import jdk.jfr.*;
import jdk.jfr.consumer.*;
import java.time.Duration;

public class Measure {
    static class Node {
        int count;
        Map<String,Node> children=new TreeMap<>();
        void draw(StringBuilder svg,double x,double width,int depth,String name){
            var label=name.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
            var y=524-depth*23;
            svg.append("<g><title>"+label+" · "+count+" samples</title><rect x='"+x+"' y='"+y+"' width='"+width+"' height='22' fill='hsl("+Math.floorMod(name.hashCode(),48)+",87%,69%)' stroke='white'/>");
            if(width>65)svg.append("<text x='"+(x+3)+"' y='"+(y+15)+"'>"+label.substring(0,Math.min(label.length(),(int)(width/8)-1))+"</text>");
            svg.append("</g>");
            for(var child:children.entrySet()){
                double size=width*child.getValue().count/count;
                child.getValue().draw(svg,x,size,depth+1,child.getKey());x+=size;
            }
        }
    }
    public static void main(String[] args)throws Exception{
        var root=Files.createTempDirectory(Path.of("target"),"measure");
        var csv=root.resolve("sample.csv");
        Main.generate(csv,1800000);
        var sql=Main.baseline(csv,4);
        var times=new ArrayList<String>();times.add("elapsed_ns");
        for(int i=-5;i<100;i++){
            long start=System.nanoTime();
            var result=Main.aggregate(csv,4,8192,root);
            long elapsed=System.nanoTime()-start;
            if(!result.equals(sql))throw new AssertionError();
            if(i>=0)times.add(Long.toString(elapsed));
        }
        Files.write(Path.of("evidence","hot.csv"),times);
        var recordingPath=root.resolve("cpu.jfr");
        try(var recording=new Recording()){
            recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(5)).withStackTrace();
            recording.start();
            for(int i=0;i<50;i++)Main.aggregate(csv,4,8192,root);
            recording.stop();recording.dump(recordingPath);
        }
        var tree=new Node();
        for(var event:RecordingFile.readAllEvents(recordingPath)){
            if(!event.getEventType().getName().equals("jdk.ExecutionSample")||event.getStackTrace()==null)continue;
            var frames=new ArrayList<>(event.getStackTrace().getFrames());Collections.reverse(frames);
            Node node=tree;node.count++;
            for(var frame:frames.subList(0,Math.min(21,frames.size()))){
                var method=frame.getMethod();
                String name=method.getType().getName()+"."+method.getName();
                node=node.children.computeIfAbsent(name,n->new Node());node.count++;
            }
        }
        if(tree.count==0)throw new IllegalStateException("No samples");
        StringBuilder svg=new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 1280 550' font-family='monospace' font-size='12'><rect width='1280' height='550' fill='white'/><text x='12' y='22'>CSV scan | "+tree.count+" JFR execution samples | wider frames occur more often</text>");
        tree.draw(svg,0,1280,0,"All frames");
        Files.writeString(Path.of("evidence","flame.svg"),svg+"</svg>");
        System.out.println(tree.count+" samples, "+recordingPath);
    }
}
