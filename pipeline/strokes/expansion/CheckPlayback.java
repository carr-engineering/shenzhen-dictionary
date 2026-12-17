import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;

import engineering.carr.hanzianimator.codec.BinaryStrokeArchive;
import engineering.carr.hanzianimator.core.*;

/** Exercise the same HZB1 decoder, timing plan and practice sessions as the app. */
class CheckPlayback {
    public static void main(String[] args) throws Exception {
        var raw = Files.readAllBytes(Path.of(args[0]));
        if (raw[0] == 31) raw = new GZIPInputStream(new ByteArrayInputStream(raw)).readAllBytes();
        var archive = new BinaryStrokeArchive(raw);
        int glyphs = 0, strokes = 0, failures = 0;
        var config = new StrokeAnimationConfig();
        var recognition = new StrokeRecognitionConfig();
        for (var row : Files.readAllLines(Path.of(args[1]))) {
            var fields = row.split("\t");
            var ch = fields[0];
            if (ch.equals("hanzi")) continue;
            try {
                var order = archive.strokeOrder(ch);
                if (order == null || order.getStrokeCount() != Integer.parseInt(fields[1]))
                    throw new IllegalStateException("missing or wrong count");
                if (!order.getSupportsPractice()) throw new IllegalStateException("no practice");
                var animation = StrokeAnimationPlanner.Companion.fromStrokeOrder(order, config);
                var end = animation.frameAt(animation.getTotalDurationMillis());
                if (!end.isFinished() || end.getCompletedStrokeIndexes().size() != order.getStrokeCount())
                    throw new IllegalStateException("animation incomplete");
                var session = new StrokeSession(order, config, recognition, 2);
                if (!session.startQuiz()) throw new IllegalStateException("cannot start quiz");
                for (var stroke : order.getStrokes()) session.submitStroke(stroke.getMedian());
                if (!session.isQuizComplete() || session.getTotalMistakes() != 0)
                    throw new IllegalStateException("median replay rejected");
                glyphs++;
                strokes += order.getStrokeCount();
            } catch (RuntimeException e) {
                System.err.println(ch + "\t" + e);
                failures++;
            }
        }
        System.out.printf("%d characters, %d strokes, %d failures, %d records in archive%n",
                glyphs, strokes, failures, archive.characters().size());
        if (glyphs == 0 || failures != 0) throw new AssertionError("Playback check failed");
    }
}
