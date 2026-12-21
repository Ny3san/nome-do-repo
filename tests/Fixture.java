import local.Dispatch;
import com.sun.tools.attach.*;
public class Fixture {
    public static void main(String[] args) throws Exception {
        String[] request={Long.toString(ProcessHandle.current().pid()),"client-native.dll"};
        if (Dispatch.active) throw new AssertionError();
        for (int i=0;i<2;i++) {
            Attach.main(request);
            if (!Dispatch.active) throw new AssertionError();
            try { Attach.main(request); throw new AssertionError(); }
            catch (AgentInitializationException ex) { if(ex.returnValue()!=2) throw ex; }
            Dispatch.tick(true,60,1,true,false,false,0);
            if (Dispatch.frame(800,600,0,0,false,false)) throw new AssertionError();
            Dispatch.stop();
            if (Dispatch.active) throw new AssertionError();
        }
        System.out.println("PASS restart and duplicate rejection");
    }
}
