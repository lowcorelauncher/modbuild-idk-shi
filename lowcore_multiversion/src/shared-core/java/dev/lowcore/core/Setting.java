package dev.lowcore.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class Setting {
    public enum Type {
        BOOL, NUMBER, MODE, COLOR, TEXT, ACTION
    }

    public final String id;
    public final String name;
    public final Type type;
    public String description = "";

    private final Object defaultValue;
    private Object value;
    private final double min;
    private final double max;
    private final double step;
    private final String[] options;

    private Supplier<Boolean> visibility = () -> true;
    private Consumer<Setting> changeListener;

    private Setting(String id, String name, Type type, Object defaultValue,
                    double min, double max, double step, String[] options) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.defaultValue = defaultValue;
        this.value = defaultValue;
        this.min = min;
        this.max = max;
        this.step = step;
        this.options = options;
    }

    public static Setting bool(String id, String name, boolean def) {
        return new Setting(id, name, Type.BOOL, def, 0, 1, 1, null);
    }

    public static Setting number(String id, String name, double def, double min, double max, double step) {
        return new Setting(id, name, Type.NUMBER, def, min, max, step, null);
    }

    public static Setting mode(String id, String name, int defIndex, String... options) {
        int clamped = (options == null || options.length == 0) ? 0 : Math.max(0, Math.min(defIndex, options.length - 1));
        return new Setting(id, name, Type.MODE, clamped, 0, Math.max(0, (options == null ? 1 : options.length) - 1), 1, options);
    }

    public static Setting color(String id, String name, int argb) {
        return new Setting(id, name, Type.COLOR, argb, 0, 0, 0, null);
    }

    public static Setting text(String id, String name, String def) {
        return new Setting(id, name, Type.TEXT, def == null ? "" : def, 0, 0, 0, null);
    }

    public static Setting action(String id, String name) {
        return new Setting(id, name, Type.ACTION, Boolean.FALSE, 0, 0, 0, null);
    }

    public Setting describe(String description) {
        this.description = description == null ? "" : description;
        return this;
    }

    public Setting withDescription(String description) {
        return describe(description);
    }

    public Setting visibleWhen(Supplier<Boolean> visibility) {
        this.visibility = visibility == null ? () -> true : visibility;
        return this;
    }

    public Setting onChange(Consumer<Setting> listener) {
        if (this.changeListener == null) {
            this.changeListener = listener;
        } else if (listener != null) {
            Consumer<Setting> prev = this.changeListener;
            this.changeListener = s -> {
                prev.accept(s);
                listener.accept(s);
            };
        }
        return this;
    }

    public boolean hasChangeListener() {
        return changeListener != null;
    }

    public boolean isVisible() {
        return visibility.get();
    }

    public boolean getBool() {
        return value instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(value));
    }

    public double getNumber() {
        if (value instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return defaultValue instanceof Number n ? n.doubleValue() : 0.0;
        }
    }

    public int getInt() {
        if (value instanceof Number n) return n.intValue();
        return (int) Math.round(getNumber());
    }

    public String getText() {
        return value == null ? "" : String.valueOf(value);
    }

    public String getMode() {
        if (options == null || options.length == 0) return "";
        int idx = Math.max(0, Math.min(getInt(), options.length - 1));
        return options[idx];
    }

    public String[] getOptions() {
        return options == null ? new String[0] : options;
    }

    public List<String> modeOptions() {
        return options == null ? List.of() : Arrays.asList(options);
    }

    public double getMin() {
        return min;
    }

    public double getMax() {
        return max;
    }

    public double getStep() {
        return step;
    }

    public void setValue(Object raw) {
        switch (type) {
            case BOOL -> this.value = raw instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(raw));
            case NUMBER -> {
                double d = raw instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(raw));
                d = Math.max(min, Math.min(max, d));
                if (step > 0) {
                    d = Math.round(d / step) * step;
                    d = Math.max(min, Math.min(max, d));
                }
                this.value = d;
            }
            case MODE -> {
                int len = options == null ? 0 : options.length;
                int idx = raw instanceof Number n ? n.intValue() : 0;
                if (raw instanceof String s && options != null) {
                    for (int i = 0; i < options.length; i++) {
                        if (options[i].equalsIgnoreCase(s)) {
                            idx = i;
                            break;
                        }
                    }
                }
                this.value = len == 0 ? 0 : Math.floorMod(idx, len);
            }
            case COLOR -> this.value = raw instanceof Number n ? n.intValue() : 0xFFFFFFFF;
            case TEXT -> this.value = raw == null ? "" : String.valueOf(raw);
            case ACTION -> this.value = Boolean.TRUE;
        }
        if (changeListener != null) changeListener.accept(this);
    }

    public void toggle() {
        if (type == Type.BOOL) {
            setValue(!getBool());
        } else if (type == Type.MODE) {
            cycle();
        } else if (type == Type.ACTION) {
            runAction();
        }
    }

    public void cycle() {
        if (type == Type.MODE && options != null && options.length > 0) {
            setValue((getInt() + 1) % options.length);
        }
    }

    public void reset() {
        setValue(defaultValue);
    }

    public void runAction() {
        if (type == Type.ACTION && changeListener != null) {
            changeListener.accept(this);
        }
    }

    public String displayValue() {
        return switch (type) {
            case BOOL -> getBool() ? "ON" : "OFF";
            case NUMBER -> formatNumber(getNumber());
            case MODE -> getMode();
            case COLOR -> String.format("#%06X", getInt() & 0xFFFFFF);
            case TEXT -> getText().isEmpty() ? "(empty)" : getText();
            case ACTION -> "Run";
        };
    }

    public static String formatNumber(double d) {
        if (Math.abs(d - Math.rint(d)) < 1e-6) {
            return Long.toString(Math.round(d));
        }
        String s = String.format(Locale.ROOT, "%.2f", d);
        while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    public JsonElement toJson() {
        return switch (type) {
            case BOOL -> new JsonPrimitive(getBool());
            case NUMBER -> new JsonPrimitive(getNumber());
            case MODE, COLOR -> new JsonPrimitive(getInt());
            case TEXT -> new JsonPrimitive(getText());
            case ACTION -> new JsonPrimitive(false);
        };
    }

    public void fromJson(JsonElement el) {
        if (el == null || !el.isJsonPrimitive()) return;
        JsonPrimitive p = el.getAsJsonPrimitive();
        try {
            switch (type) {
                case BOOL -> {
                    if (p.isBoolean()) setValue(p.getAsBoolean());
                }
                case NUMBER -> {
                    if (p.isNumber()) setValue(p.getAsDouble());
                }
                case MODE -> {
                    if (p.isNumber()) setValue(p.getAsInt());
                    else if (p.isString()) setValue(p.getAsString());
                }
                case COLOR -> {
                    if (p.isNumber()) {
                        setValue((int) p.getAsLong());
                    } else if (p.isString()) {
                        String hs = p.getAsString().trim();
                        if (hs.startsWith("#")) hs = hs.substring(1);
                        else if (hs.startsWith("0x") || hs.startsWith("0X")) hs = hs.substring(2);
                        if (!hs.isEmpty() && hs.length() <= 8) {
                            int parsed = (int) Long.parseLong(hs, 16);
                            if (hs.length() <= 6) parsed |= 0xFF000000;
                            setValue(parsed);
                        }
                    }
                }
                case TEXT -> {
                    if (p.isString()) setValue(p.getAsString());
                }
                case ACTION -> {
                }
            }
        } catch (RuntimeException ignored) {
        }
    }
}
