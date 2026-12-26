package dev.starship.client;

import dev.starship.cabin.CabinEntity;
import dev.starship.core.geometry.Point;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;

/** Keep the game's choice of sample and random pitch. Only the location moves with the deck. */
final class CabinBlockSound implements TickableSoundInstance {
    private final SimpleSoundInstance source;
    private final CabinEntity ship;
    private final int epoch;
    private final Point local;
    private Point at;

    CabinBlockSound(SimpleSoundInstance source, CabinEntity ship, Point local) {
        this.source = source;
        this.ship = ship;
        this.epoch = ship.epoch();
        this.local = local;
        tick();
    }

    @Override public boolean isStopped() { return ship.isRemoved() || epoch != ship.epoch(); }
    @Override public void tick() { at = ship.pose().world(local); }
    @Override public double getX() { return at.x(); }
    @Override public double getY() { return at.y(); }
    @Override public double getZ() { return at.z(); }
    @Override public ResourceLocation getLocation() { return source.getLocation(); }
    @Override public WeighedSoundEvents resolve(SoundManager manager) { return source.resolve(manager); }
    @Override public Sound getSound() { return source.getSound(); }
    @Override public SoundSource getSource() { return source.getSource(); }
    @Override public float getVolume() { return source.getVolume(); }
    @Override public float getPitch() { return source.getPitch(); }
    @Override public Attenuation getAttenuation() { return source.getAttenuation(); }
    @Override public boolean isLooping() { return source.isLooping(); }
    @Override public boolean isRelative() { return source.isRelative(); }
    @Override public int getDelay() { return source.getDelay(); }
}
