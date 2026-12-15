package rearth.oritech.spaceage.client.drone;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Input;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import rearth.oritech.spaceage.entity.DroneVehicleEntity;

public final class DroneControls {

    private static final int DISMOUNT_WINDOW_TICKS = 20;

    private DroneVehicleEntity riddenDrone;
    private int dismountDeadline = -1;
    private boolean dismountRequested;

    public void onMovementInput(MovementInputUpdateEvent event) {

        var drone = event.getEntity().getVehicle() instanceof DroneVehicleEntity vehicle ? vehicle : null;
        updateRide(drone);
        if (drone == null) return;

        var input = event.getInput().keyPresses;
        drone.setFlightInput(input);
        // Send sneak to vanilla only for a confirmed dismount. A held key never counts as two presses.
        event.getInput().keyPresses = new Input(input.forward(), input.backward(), input.left(), input.right(),
                input.jump(), dismountRequested, input.sprint());
        dismountRequested = false;
    }

    public void onKeyInput(InputEvent.Key event) {

        if (event.getAction() == InputConstants.PRESS) onDismountKey(InputConstants.getKey(event.getKeyEvent()));
    }

    public void onMouseInput(InputEvent.MouseButton.Post event) {

        if (event.getAction() == InputConstants.PRESS)
            onDismountKey(InputConstants.Type.MOUSE.getOrCreate(event.getButton()));
    }

    public void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {

        updateRide(null);
    }

    private void onDismountKey(InputConstants.Key key) {

        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (minecraft.screen != null || player == null || !(player.getVehicle() instanceof DroneVehicleEntity drone)
                || !minecraft.options.keyShift.isActiveAndMatches(key)) return;

        updateRide(drone);
        if (player.tickCount <= dismountDeadline) {
            dismountRequested = true;
            dismountDeadline = -1;
        } else {
            dismountDeadline = player.tickCount + DISMOUNT_WINDOW_TICKS;
            minecraft.gui.setOverlayMessage(Component.translatable("overlay.oritech_space_age.drone_dismount",
                    minecraft.options.keyShift.getTranslatedKeyMessage()), false);
        }
    }

    private void updateRide(DroneVehicleEntity drone) {

        if (riddenDrone == drone) return;
        riddenDrone = drone;
        dismountDeadline = -1;
        dismountRequested = false;
        if (drone != null) {
            var minecraft = Minecraft.getInstance();
            var controls = Component.translatable("overlay.oritech_space_age.drone_controls",
                    minecraft.options.keyJump.getTranslatedKeyMessage(), minecraft.options.keySprint.getTranslatedKeyMessage(),
                    minecraft.options.keyShift.getTranslatedKeyMessage());
            minecraft.gui.setOverlayMessage(controls, false);
        }
    }
}
