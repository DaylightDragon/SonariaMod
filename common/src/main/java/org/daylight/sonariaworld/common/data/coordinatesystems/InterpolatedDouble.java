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
public class InterpolatedDouble {
    @Getter
    private double value;
    @Getter
    private double valueO;

    @Getter(AccessLevel.NONE)
    private boolean initialized = false; // it fills the second value automatically
    @Getter(AccessLevel.NONE)
    private boolean dirty = true;
    @Getter(AccessLevel.NONE)
    private double interpolatedValue;

    public double getDeltaDistance() {
        return Math.abs(value - valueO);
    }

    public InterpolatedDouble setAll(double value) {
        this.value = value;
        this.valueO = value;
        this.dirty = true;
        this.initialized = true;
        return this;
    }

    public InterpolatedDouble setValues(double value, double valueO) {
        this.value = value;
        this.valueO = valueO;
        this.dirty = true;
        this.initialized = true;
        return this;
    }

    public InterpolatedDouble setValue(double value) {
        this.value = value;
        if(!initialized) {
            this.valueO = value;
            this.initialized = true;
        }
        this.dirty = true;
        return this;
    }

    public InterpolatedDouble setValueO(double value0) {
        this.valueO = value0;
        if(!initialized) {
            this.value = valueO;
            this.initialized = true;
        }
        this.dirty = true;
        return this;
    }

    public InterpolatedDouble setNewAndShift(double value) {
        this.valueO = this.value;
        this.value = value;
        this.dirty = true;
        this.initialized = true;
        return this;
    }

    public double getInterpolated(float delta) {
        if(dirty) {
            interpolatedValue = Mth.rotLerp(
                    delta,
                    valueO,
                    value
            );
        }

        return interpolatedValue;
    }

    public double getInterpolatedRotation(float delta) {
        if(dirty) {
            interpolatedValue = Mth.lerp(
                    delta,
                    valueO,
                    value
            );
        }

        return interpolatedValue;
    }

    public InterpolatedDouble copyFrom(InterpolatedDouble interpolatedDouble) {
        this.valueO = interpolatedDouble.valueO;
        this.value = interpolatedDouble.value;
        this.initialized = true;
        return this;
    }

    @Override
    public String toString() {
        return "InterpolatedDouble{" +
                valueO +
                "->" + value +
                '}';
    }
}
