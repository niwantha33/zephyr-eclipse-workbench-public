// SPDX-License-Identifier: Apache-2.0
import io.github.niwantha33.zew.core.VisualSystemGenerator;
import io.github.niwantha33.zew.core.VisualSystemModel;
import io.github.niwantha33.zew.core.VisualSystemModel.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Compile-only fixture: exercise every generated Zephyr resource and operation. */
public final class VisualSystemFirmwareProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected a fresh application directory.");
        Path app = Path.of(args[0]);
        var model = new VisualSystemModel();
        Node thread = model.add(Kind.THREAD, "Producer", 20, 20);
        model.configureThread(thread.id(), new ThreadSettings(1, Activation.PERIODIC, 10000, 10000, 1000, 1024));
        Node cooperative = model.add(Kind.THREAD, "Cooperative", 20, 120);
        model.configureThread(cooperative.id(), new ThreadSettings(-2, Activation.APERIODIC, 0, 0, 0, 1024));
        for (ResourceSettings settings : new ResourceSettings[] {
                new QueueSettings(4, 8, 4), new MutexSettings(), new SemaphoreSettings(0, 2),
                new EventSettings(1), new TimerSettings(1000, 0) }) {
            Node resource = model.add(settings.kind(), settings.kind().name(), 220, model.nodes().size() * 90);
            model.configureResource(resource.id(), settings);
            for (Operation op : Operation.values()) {
                if (op != Operation.GENERIC && op.supports(Kind.THREAD, resource.kind()))
                    model.connect(new Link(thread.id(), resource.id(), op, op.needsMask() ? 1 : 0));
            }
        }
        var generated = VisualSystemGenerator.generate(model);
        Files.createDirectory(app);
        for (var file : generated.files().entrySet())
            Files.writeString(app.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        Files.writeString(app.resolve("design.zewsystem"), model.serialize(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        System.out.println("VSD_GENERATED_FIXTURE: " + model.nodes().size() + " nodes, " + model.links().size() + " operations");
    }
}
