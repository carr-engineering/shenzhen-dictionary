import ai.onnxruntime.*;
import java.io.File;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * Runs on a Qualcomm phone (tools/compile-qualcomm-detector.sh):
 *
 *   NpuModels make  <dir> <height>x<width>:<model>:<NPU memory in MB> ...   compiles the detector for the phone's NPU
 *   NpuModels check <dir> <height>x<width> ...                             loads the results, compares them with the CPU
 */
public class NpuModels {
    static final String PROVIDER = "QNNExecutionProvider";

    public static void main(String[] a) throws Exception {
        String dir = a[1], plugin = dir + "/lib/libonnxruntime_providers_qnn.so";
        OrtEnvironment e = OrtEnvironment.getEnvironment();
        // Registered twice for the reason in QualcommDetector.kt.
        e.registerExecutionProviderLibrary(PROVIDER + ".virtual", plugin);
        e.registerExecutionProviderLibrary(PROVIDER, plugin);
        OrtEpDevice npu = e.getEpDevices().stream().filter(d -> d.getEpName().equals(PROVIDER)).findFirst().get();
        boolean ok = true;
        for (String job : Arrays.asList(a).subList(2, a.length)) {
            try {
                if (a[0].equals("make")) make(e, npu, dir, job.split(":")); else ok &= check(e, npu, dir, job);
            } catch (Exception x) {
                System.out.println(job + ": FAILED " + x.getMessage());
                ok = false;
            }
        }
        System.out.println(ok ? "ALL OK" : "NOT OK");
    }

    static void make(OrtEnvironment e, OrtEpDevice npu, String dir, String[] job) throws Exception {
        String[] size = job[0].split("x");
        File out = new File(dir, "det-" + job[0] + ".onnx");
        out.delete();
        long start = System.nanoTime();
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            o.setSymbolicDimensionValue("p2o.DynamicDimension.0", 1);
            o.setSymbolicDimensionValue("p2o.DynamicDimension.1", Long.parseLong(size[0]));
            o.setSymbolicDimensionValue("p2o.DynamicDimension.2", Long.parseLong(size[1]));
            o.addConfigEntry("session.disable_cpu_ep_fallback", "1");
            o.addConfigEntry("ep.context_enable", "1");
            o.addConfigEntry("ep.context_embed_mode", "1");
            o.addConfigEntry("ep.context_file_path", out.getPath());
            o.addExecutionProvider(List.of(npu), Map.of("backend_path", "libQnnHtp.so", "htp_graph_finalization_optimization_mode", "3", "vtcm_mb", job[2]));
            e.createSession(Files.readAllBytes(Paths.get(dir, job[1])), o).close();
        }
        System.out.printf("%s: compiled in %.0f s, %d bytes%n", job[0], (System.nanoTime() - start) / 1e9, out.length());
    }

    /** A page of dark bars on white, which the detector takes for lines of text, unless there is an image `<size>.bin`. */
    static FloatBuffer input(String dir, String name, int h, int w) throws Exception {
        FloatBuffer in = ByteBuffer.allocateDirect(12 * h * w).order(ByteOrder.nativeOrder()).asFloatBuffer();
        File image = new File(dir, name + ".bin");
        if (image.exists()) in.put(ByteBuffer.wrap(Files.readAllBytes(image.toPath())).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer());
        else for (int i = 0; i < 3 * h * w; i++) {
            int y = i / w % h, x = i % w;
            in.put(y % 90 > 50 && y % 90 < 80 && x > 60 && x < w - 60 && (x / 5 + y / 7) % 3 != 0 && x % 34 > 5 ? -1.8f : 2f);
        }
        return in;
    }

    static float[] run(OrtEnvironment e, OrtSession s, FloatBuffer in, int h, int w) throws Exception {
        in.rewind();
        try (OnnxTensor t = OnnxTensor.createTensor(e, in, new long[]{1, 3, h, w}); OrtSession.Result r = s.run(Map.of(s.getInputNames().iterator().next(), t))) {
            float[] map = new float[h * w];
            ((OnnxTensor) r.get(0)).getFloatBuffer().get(map);
            return map;
        }
    }

    static boolean check(OrtEnvironment e, OrtEpDevice npu, String dir, String name) throws Exception {
        int h = Integer.parseInt(name.split("x")[0]), w = Integer.parseInt(name.split("x")[1]);
        FloatBuffer in = input(dir, name, h, w);
        float[] fast = null, slow;
        double load, best = 1e9, cpu;
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.addConfigEntry("session.disable_cpu_ep_fallback", "1");
            o.addExecutionProvider(List.of(npu), Map.of("backend_path", "libQnnHtp.so", "htp_performance_mode", "burst"));
            long t = System.nanoTime();
            try (OrtSession s = e.createSession(dir + "/det-" + name + ".onnx", o)) {
                load = (System.nanoTime() - t) / 1e6;
                for (int i = 0; i < 6; i++) { t = System.nanoTime(); fast = run(e, s, in, h, w); best = Math.min(best, (System.nanoTime() - t) / 1e6); }
            }
        }
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions(); OrtSession s = e.createSession(dir + "/det.onnx", o)) {
            long t = System.nanoTime();
            slow = run(e, s, in, h, w);
            cpu = (System.nanoTime() - t) / 1e6;
        }
        int both = 0, any = 0;
        for (int i = 0; i < fast.length; i++) { boolean x = fast[i] > .3f, y = slow[i] > .3f; if (x && y) both++; if (x || y) any++; }
        // The app's own condition for using an engine (DetectorEngines).
        boolean ok = any > 0 && both >= .9 * any && best <= .8 * cpu;
        System.out.printf("%s: loaded in %.0f ms, NPU %.0f ms, CPU %.0f ms, %d text pixels, overlap %.1f%% %s%n", name, load, best, cpu, any, any == 0 ? 0 : 100.0 * both / any, ok ? "ok" : "NOT OK");
        return ok;
    }
}
