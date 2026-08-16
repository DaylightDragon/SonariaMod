package org.daylight.sonariaworld.common.data.coordinatesystems;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import net.minecraft.util.Mth;

@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain=true)
public class InterpolatedFloat {
    @Getter
    private float value;
    @Getter
    private float valueO;

    @Getter(AccessLevel.NONE)
    private boolean initialized = false; // it fills the second value automatically
    @Getter(AccessLevel.NONE)
    private boolean dirty = true;
    @Getter(AccessLevel.NONE)
    private float interpolatedValue;

    public float getDeltaDistance() {
        return Math.abs(value - valueO);
    }

    public InterpolatedFloat setAll(float value) {
        this.value = value;
        this.valueO = value;
        this.dirty = true;
        this.initialized = true;
        return this;
    }

    /**
     * IMPORTANT: OLD VALUE LAST!
     * @param value new value
     * @param valueO old value
     * @return same object
     */
    public InterpolatedFloat setValues(float value, float valueO) {
        this.value = value;
        this.valueO = valueO;
        this.dirty = true;
        this.initialized = true;
        return this;
    }

    public InterpolatedFloat setValue(float value) {
        this.value = value;
        if(!initialized) {
            this.valueO = value;
            this.initialized = true;
        }
        this.dirty = true;
        return this;
    }

    public InterpolatedFloat setValueO(float value0) {
        this.valueO = value0;
        if(!initialized) {
            this.value = valueO;
            this.initialized = true;
        }
        this.dirty = true;
        return this;
    }

    public InterpolatedFloat setNewAndShift(float value) {
        this.valueO = this.value;
        this.value = value;
        this.dirty = true;
        this.initialized = true;
        return this;
    }

    public float getInterpolated(float delta) {
        if(dirty) {
            interpolatedValue = Mth.rotLerp(
                    delta,
                    valueO,
                    value
            );
        }

        return interpolatedValue;
    }

    public float getInterpolatedRotation(float delta) {
        if(dirty) {
            interpolatedValue = Mth.lerp(
                    delta,
                    valueO,
                    value
            );
        }

        return interpolatedValue;
    }

    public InterpolatedFloat copyFrom(InterpolatedFloat interpolatedFloat) {
        this.valueO = interpolatedFloat.valueO;
        this.value = interpolatedFloat.value;
        this.initialized = true;
        return this;
    }

    @Override
    public String toString() {
        return "InterpolatedFloat{" +
                valueO +
                "->" + value +
                '}';
    }
}
