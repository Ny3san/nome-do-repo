import com.sun.tools.attach.VirtualMachine;
import java.nio.file.Path;

public class Attach {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.out.println("Usage: java -jar attach-helper.jar PID client-native.dll");
            VirtualMachine.list().stream().filter(v -> v.displayName().contains("KnotClient")
                || v.displayName().startsWith("Fixture")).forEach(v -> System.out.println(v.id()));
            return;
        }
        var dll = Path.of(args[1]).toRealPath();
        if (!dll.getFileName().toString().equals("client-native.dll")) throw new IllegalArgumentException();
        var vm = VirtualMachine.attach(args[0]);
        try {
            if (!"true".equals(vm.getSystemProperties().getProperty("client.development")))
                throw new IllegalStateException("Launch test JVM with -Dclient.development=true");
            vm.loadAgentPath(dll.toString(), "abi=5");
            System.out.println("Agent accepted");
        } finally { vm.detach(); }
    }
}
