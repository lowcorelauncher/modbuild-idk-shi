package dev.lowcore.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Keyboard & entity input bridge for MC 26.3+ (SDL / InputConstants.Type.KEYBOARD + SwingState compatibility). */
public final class VersionInputBridge {
    private static volatile boolean swingLookupDone = false;
    private static Method mIsSwinging = null;
    private static Method mGetAttackAnim = null;
    private static Method mGetCurrentSwing = null;
    private static Method mSubIsSwinging = null;
    private static Field fSubSwinging = null;
    private static Field fSubSwingTime = null;
    private static Field fDirectSwinging = null;
    private static Field fSwingState = null;

    private VersionInputBridge() {
    }

    public static InputConstants.Type keyboardType() {
        return InputConstants.Type.KEYBOARD;
    }

    public static boolean isKeyDown(Minecraft client, int key) {
        return key >= 0 && InputConstants.isKeyDown(key);
    }

    private static void initSwingLookup() {
        if (swingLookupDone) return;
        swingLookupDone = true;
        try {
            Method m = LivingEntity.class.getMethod("isSwinging");
            if (m.getReturnType() == boolean.class) {
                mIsSwinging = m;
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Method m = LivingEntity.class.getMethod("getCurrentSwing");
            mGetCurrentSwing = m;
            inspectSwingSubType(m.getReturnType());
            if (mSubIsSwinging != null || fSubSwinging != null || fSubSwingTime != null) {
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Method m = LivingEntity.class.getMethod("getAttackAnim", float.class);
            if (m.getReturnType() == float.class) {
                mGetAttackAnim = m;
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = LivingEntity.class.getDeclaredField("swinging");
            f.setAccessible(true);
            if (f.getType() == boolean.class) {
                fDirectSwinging = f;
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = LivingEntity.class.getDeclaredField("swingState");
            f.setAccessible(true);
            fSwingState = f;
            inspectSwingSubType(f.getType());
        } catch (Throwable ignored) {
        }
    }

    private static void inspectSwingSubType(Class<?> cls) {
        if (cls == null) return;
        try {
            Method m = cls.getMethod("isSwinging");
            if (m.getReturnType() == boolean.class) {
                mSubIsSwinging = m;
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = cls.getDeclaredField("swinging");
            f.setAccessible(true);
            if (f.getType() == boolean.class) {
                fSubSwinging = f;
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = cls.getDeclaredField("swingTime");
            f.setAccessible(true);
            if (f.getType() == int.class) {
                fSubSwingTime = f;
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean readSubSwingState(Object stateObj) throws Throwable {
        if (stateObj == null) return false;
        if (mSubIsSwinging != null) return (boolean) mSubIsSwinging.invoke(stateObj);
        if (fSubSwinging != null) return fSubSwinging.getBoolean(stateObj);
        if (fSubSwingTime != null) return fSubSwingTime.getInt(stateObj) > 0;
        return false;
    }

    public static boolean isEntitySwinging(LivingEntity le) {
        if (le == null) return false;
        if (!swingLookupDone) {
            initSwingLookup();
        }
        try {
            if (mIsSwinging != null) return (boolean) mIsSwinging.invoke(le);
            if (mGetCurrentSwing != null) return readSubSwingState(mGetCurrentSwing.invoke(le));
            if (mGetAttackAnim != null) return ((float) mGetAttackAnim.invoke(le, 1.0f)) > 0.0f;
            if (fDirectSwinging != null) return fDirectSwinging.getBoolean(le);
            if (fSwingState != null) return readSubSwingState(fSwingState.get(le));
        } catch (Throwable ignored) {
        }
        return false;
    }
}
