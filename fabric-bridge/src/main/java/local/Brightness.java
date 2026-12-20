package local;

import java.util.function.DoubleSupplier;
import java.util.function.DoubleConsumer;

public final class Brightness {
    private boolean owned;
    private double original, applied;

    public boolean update(int percent, DoubleSupplier read, DoubleConsumer write) {
        double current=read.getAsDouble();
        if (owned && current!=applied) {
            owned=false;
            return false;
        }
        if (percent==-1) {
            if (owned) {
                write.accept(original);
                owned=false;
            }
            return true;
        }
        if (percent<0 || percent>100 || !Double.isFinite(current) || current<0 || current>1) return false;
        double target=percent/100.0;
        if (!owned) original=current;
        if (current!=target) write.accept(target);
        if (read.getAsDouble()!=target) return false;
        owned=true;
        applied=target;
        return true;
    }
}
