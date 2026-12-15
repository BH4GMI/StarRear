package com.live2d.sdk.cubism.framework.motion;

import com.live2d.sdk.cubism.framework.CubismFramework;
import com.live2d.sdk.cubism.framework.motion.CubismMotionInternal.CubismMotionData;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

public class MotionCheck {
    static volatile float sink;

    static long run(CubismMotion m, boolean rust) {
        CubismMotionData d = m.motionData;
        RearMotion r = m.rearMotion;
        float sum = 0;
        long start = System.nanoTime();
        for (int frame=0; frame<2000; frame++) {
            float time = (frame / 30f) % d.duration;
            if (rust && !r.update(time,false,d.duration)) throw new AssertionError();
            for (int i=0;i<d.curveCount;i++) {
                sum += rust ? r.value(i) : m.evaluateCurve(d,i,time,false,d.duration);
            }
        }
        sink = sum;
        return (System.nanoTime()-start)/2000;
    }

    public static void main(String[] args) throws Exception {
        CubismFramework.startUp(null);
        CubismFramework.initialize();
        long samples=0;
        int files=0;
        for (String dir:args) for (File f:new File(dir).listFiles()) {
            if (!f.getName().endsWith(".motion3.json")) continue;
            CubismMotion m = CubismMotion.create(Files.readAllBytes(f.toPath()),false);
            CubismMotionData d = m.motionData;
            if (m.rearMotion==null) throw new AssertionError(f);
            files++;
            for (int mode=0;mode<2;mode++) {
                boolean loop=mode==1;
                float duration=d.duration+(loop?1f/d.fps:0);
                for(int step=0;step<=301;step++){
                    float t=step<=240 ? step*duration/240f : ((step*37)%61)*duration/61f;
                    if(!m.rearMotion.update(t,loop,duration)) throw new AssertionError();
                    for(int i=0;i<d.curveCount;i++){
                        float ref=m.evaluateCurve(d,i,t,loop,duration);
                        float val=m.rearMotion.value(i);
                        if(Float.floatToIntBits(ref)!=Float.floatToIntBits(val))
                            throw new AssertionError(f+" t="+t+" curve="+i+" ref="+ref+" rust="+val);
                        samples++;
                    }
                }
            }
            if(f.getName().startsWith("idle")){
                long[] java=new long[9], rust=new long[9];
                for(int i=0;i<9;i++){
                    if(i%2==0){java[i]=run(m,false);rust[i]=run(m,true);}
                    else {rust[i]=run(m,true);java[i]=run(m,false);}
                }
                Arrays.sort(java);
                Arrays.sort(rust);
                System.out.println(f+" ns/update sdk="+java[4]+" rust="+rust[4]);
            }
        }
        System.out.println("PASS files="+files+" bit-identical samples="+samples);
    }
}
