import local.Brightness;
public class BrightnessTest {
    static double value=.35;
    static Brightness light=new Brightness();
    static boolean apply(int percent) { return light.update(percent,()->value,v->value=v); }
    public static void main(String[] args) {
        if(apply(101) || value!=.35) throw new AssertionError();
        if(light.update(100,()->value,v->{})) throw new AssertionError();
        if(!apply(100) || value!=1 || !apply(75) || value!=.75) throw new AssertionError();
        if(!apply(-1) || value!=.35) throw new AssertionError();
        apply(90); value=.4;
        if(apply(90) || !apply(-1) || value!=.4) throw new AssertionError();
        apply(0); apply(-1);
        if(value!=.4) throw new AssertionError();
        System.out.println("PASS gamma rejection, restore, manual priority");
    }
}
