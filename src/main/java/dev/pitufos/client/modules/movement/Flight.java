package dev.pitufos.client.modules.movement;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.world.phys.Vec3;

public class Flight extends Module {

    private final ModeSetting modo = add(
        new ModeSetting("Modo", "Abilities", new String[]{"Abilities", "Velocity"})
    );
    private final NumberSetting velocidade = add(
        new NumberSetting("Velocidade", 1.0, 0.1, 5.0, 0.1)
    );

    // Estado salvo pra restaurar quando desligar
    private boolean salvou = false;
    private boolean origMayfly;
    private boolean origFlying;
    private float   origFlyingSpeed;

    public Flight() {
        super("Flight",
              "Permite voar (criativo via abilities ou sobrevivencia via velocity).",
              Category.MOVEMENT,
              "Movimento");
    }

    @Override
    public void onEnable() {
        if (mc.player == null) return;

        if (modo.is("Abilities")) {
            salvou = true;
            origMayfly       = mc.player.getAbilities().mayfly;
            origFlying       = mc.player.getAbilities().flying;
            origFlyingSpeed  = mc.player.getAbilities().getFlyingSpeed();

            mc.player.getAbilities().mayfly = true;
            mc.player.getAbilities().flying = true;
            mc.player.getAbilities().setFlyingSpeed(velocidade.flt());
        }
    }

    @Override
    public void onTick() {
        if (mc.player == null || mc.level == null) return;

        if (modo.is("Abilities")) {
            // Mantem voo ligado enquanto o modulo estiver ativo
            mc.player.getAbilities().mayfly = true;
            mc.player.getAbilities().setFlyingSpeed(velocidade.flt());
            if (!mc.player.getAbilities().flying) {
                mc.player.getAbilities().flying = true;
            }
        } else {
            // Velocity: voo em sobrevivencia (nao depende de abilities)
            boolean subir = mc.options.keyJump.isDown() || mc.options.keyUp.isDown();
            boolean descer = mc.options.keyShift.isDown();
            double vel = velocidade.dbl() * 0.5;

            Vec3 atual = mc.player.getDeltaMovement();
            double novoY;
            if (subir)       novoY =  vel;
            else if (descer) novoY = -vel;
            else             novoY = 0.0;

            mc.player.setDeltaMovement(atual.x, novoY, atual.z);
            mc.player.fallDistance = 0.0f;
        }
    }

    @Override
    public void onDisable() {
        if (mc.player == null) return;

        if (modo.is("Abilities") && salvou) {
            mc.player.getAbilities().mayfly = origMayfly;
            mc.player.getAbilities().flying = origFlying;
            mc.player.getAbilities().setFlyingSpeed(origFlyingSpeed);
            salvou = false;
        }
    }
}
