/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.api.utils;

import baritone.api.BaritoneAPI;
import baritone.api.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

import java.awt.*;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class SettingsUtil {

    public static final String SETTINGS_DEFAULT_NAME = "settings.txt";
    private static final Pattern SETTING_PATTERN = Pattern.compile("^(?<setting>[^ ]+) +(?<value>.+)"); // key and value split by the first space

    /**
     * Lines of the settings file we couldn't make sense of (a block of a mod that's gone, a setting of another version),
     * by the lowercase name of the setting. They're written back when saving, until the setting is set or reset
     */
    private static final Map<String, String> unreadable = new LinkedHashMap<>();

    /**
     * Those of the unreadable lines that turned their setting off
     */
    private static final Set<String> takenForOff = new HashSet<>();

    // what the settings file can say for false, or true, with quotes or a comment and such around it
    private static final Pattern SWITCH_PATTERN = Pattern.compile("[\"'=:\\s]*(true|false|no|off|0|n|disabled?)[\"';,.\\s]*((#|//).*)?");
    // "yes", "treu", "true or false", "on": not good enough to turn a setting on, but not meant to turn it off either
    private static final Pattern YES_PATTERN = Pattern.compile("[\"'=:\\s]*((true|yes|on|1)\\b.*|([ty]\\w*|enabled?)[\"';,.\\s]*((#|//).*)?)");

    private static boolean isComment(String line) {
        return line.startsWith("#") || line.startsWith("//");
    }

    private static void forEachLine(Path file, Consumer<String> consumer) throws IOException {
        // Files.newBufferedReader gives up on the whole file over a single byte that isn't utf-8
        try (BufferedReader scan = new BufferedReader(new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = scan.readLine()) != null) {
                if (line.startsWith("\uFEFF")) {
                    line = line.substring(1); // some editors put a byte order mark at the start
                }
                if (line.isEmpty() || isComment(line)) {
                    continue;
                }
                consumer.accept(line);
            }
        }
    }

    public static synchronized void readAndApply(Settings settings, String settingsName) {
        forgetAllUnreadable();
        try {
            forEachLine(settingsByName(settingsName), line -> {
                Matcher matcher = SETTING_PATTERN.matcher(line);
                if (!matcher.matches()) {
                    Helper.HELPER.logDirect("Invalid syntax in setting file: " + line);
                    if (!line.isBlank()) {
                        unreadable.put(line.trim().split(" +")[0].toLowerCase(Locale.ROOT), line);
                    }
                    return;
                }

                String settingName = matcher.group("setting").toLowerCase(Locale.ROOT);
                String settingValue = matcher.group("value");
                // TODO remove soonish
                if ("allowjumpat256".equals(settingName)) {
                    settingName = "allowjumpatbuildlimit";
                }
                Settings.Setting setting = settings.byLowerName.get(settingName);
                boolean isSwitch = setting != null && setting.getValueClass() == Boolean.class;
                if (isSwitch) {
                    settingValue = settingValue.toLowerCase(Locale.ROOT);
                    Matcher word = SWITCH_PATTERN.matcher(settingValue);
                    if (word.matches()) {
                        settingValue = word.group(1).equals("true") ? "true" : "false";
                    }
                }
                try {
                    parseAndApply(settings, settingName, settingValue);
                } catch (Exception ex) {
                    String result = "";
                    if (isSwitch) {
                        // the default isn't safe here, that has the bot break blocks after a typo in allowBreak false. only
                        // settings that aren't at their default are saved, so a line for one that is on is there to turn it off
                        if (!YES_PATTERN.matcher(settingValue).matches()) {
                            setting.value = false;
                            takenForOff.add(settingName);
                        }
                        result = ". It has to be true or false. " + setting.getName() + " is " + ((Boolean) setting.value ? "on" : "off");
                    }
                    Helper.HELPER.logDirect("Unable to parse line " + line + result);
                    unreadable.put(settingName, line);
                    ex.printStackTrace();
                }
            });
        } catch (NoSuchFileException ignored) {
            Helper.HELPER.logDirect("Baritone settings file not found, resetting.");
        } catch (Exception ex) {
            Helper.HELPER.logDirect("Exception while reading Baritone settings, some settings may be reset to default values!");
            ex.printStackTrace();
        }
    }

    public static synchronized void save(Settings settings) {
        try {
            // something other than #set can have turned them on since
            takenForOff.removeIf(name -> Boolean.TRUE.equals(settings.byLowerName.get(name).value) && unreadable.remove(name) != null);
            Path file = settingsByName(SETTINGS_DEFAULT_NAME);
            if (Files.isSymbolicLink(file)) {
                // or we'd replace the link and leave the file it points to as it was, if there is one yet
                file = Files.exists(file) ? file.toRealPath() : file.resolveSibling(Files.readSymbolicLink(file));
            }
            // write it next to the old one first. writing over the old one leaves nothing if it goes wrong halfway
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            try (BufferedWriter out = Files.newBufferedWriter(temp)) {
                for (Settings.Setting setting : modifiedSettings(settings)) {
                    if (takenForOff.contains(setting.getName().toLowerCase(Locale.ROOT))) {
                        continue; // it's still off, and its line is kept as it was
                    }
                    forgetUnreadable(setting.getName());
                    out.write(settingToString(setting) + "\n");
                }
                for (String line : unreadable.values()) {
                    out.write(line + "\n");
                }
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception ex) {
            Helper.HELPER.logDirect("Exception thrown while saving Baritone settings!");
            ex.printStackTrace();
        }
    }

    /**
     * Stop keeping the line of the settings file that couldn't be read for this setting, if there was one
     *
     * @param settingName The name of the setting, which doesn't have to exist
     * @return Whether there was one
     */
    public static synchronized boolean forgetUnreadable(String settingName) {
        takenForOff.remove(settingName.toLowerCase(Locale.ROOT));
        return unreadable.remove(settingName.toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * The same for all of them
     */
    public static synchronized void forgetAllUnreadable() {
        takenForOff.clear();
        unreadable.clear();
    }

    /**
     * @param name The name of a file in the baritone directory
     * @return Whether there is such a settings file to load
     */
    public static boolean settingsFileExists(String name) {
        return Files.isRegularFile(settingsByName(name));
    }

    private static Path settingsByName(String name) {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("baritone").resolve(name);
    }

    public static List<Settings.Setting> modifiedSettings(Settings settings) {
        List<Settings.Setting> modified = new ArrayList<>();
        for (Settings.Setting setting : settings.allSettings) {
            if (setting.value == null) {
                System.out.println("NULL SETTING?" + setting.getName());
                continue;
            }
            if (setting.isJavaOnly()) {
                continue; // NO
            }
            if (setting.value == setting.defaultValue) {
                continue;
            }
            modified.add(setting);
        }
        return modified;
    }

    /**
     * Gets the type of a setting and returns it as a string, with package names stripped.
     * <p>
     * For example, if the setting type is {@code java.util.List<java.lang.String>}, this function returns
     * {@code List<String>}.
     *
     * @param setting The setting
     * @return The type
     */
    public static String settingTypeToString(Settings.Setting setting) {
        return setting.getType().getTypeName()
                .replaceAll("(?:\\w+\\.)+(\\w+)", "$1");
    }

    public static <T> String settingValueToString(Settings.Setting<T> setting, T value) throws IllegalArgumentException {
        Parser io = Parser.getParser(setting.getType());

        if (io == null) {
            throw new IllegalStateException("Missing " + setting.getValueClass() + " " + setting.getName());
        }

        return io.toString(setting.getType(), value);
    }

    public static String settingValueToString(Settings.Setting setting) throws IllegalArgumentException {
        //noinspection unchecked
        return settingValueToString(setting, setting.value);
    }

    public static String settingDefaultToString(Settings.Setting setting) throws IllegalArgumentException {
        //noinspection unchecked
        return settingValueToString(setting, setting.defaultValue);
    }

    public static String maybeCensor(int coord) {
        if (BaritoneAPI.getSettings().censorCoordinates.value) {
            return "<censored>";
        }

        return Integer.toString(coord);
    }

    public static String settingToString(Settings.Setting setting) throws IllegalStateException {
        if (setting.isJavaOnly()) {
            return setting.getName();
        }

        return setting.getName() + " " + settingValueToString(setting);
    }

    /**
     * Deprecated. Use {@link Settings.Setting#isJavaOnly()} instead.
     *
     * @param setting The Setting
     * @return true if the setting can not be set or read by the user
     */
    @Deprecated
    public static boolean javaOnlySetting(Settings.Setting setting) {
        return setting.isJavaOnly();
    }

    public static void parseAndApply(Settings settings, String settingName, String settingValue) throws IllegalStateException, NumberFormatException {
        Settings.Setting setting = settings.byLowerName.get(settingName);
        if (setting == null) {
            throw new IllegalStateException("No setting by that name");
        }
        Class intendedType = setting.getValueClass();
        ISettingParser ioMethod = Parser.getParser(setting.getType());
        Object parsed = ioMethod.parse(setting.getType(), settingValue);
        if (!intendedType.isInstance(parsed)) {
            throw new IllegalStateException(ioMethod + " parser returned incorrect type, expected " + intendedType + " got " + parsed + " which is " + parsed.getClass());
        }
        setting.value = parsed;
        forgetUnreadable(settingName);
    }

    private static Boolean parseBoolean(String str) {
        switch (str.trim().toLowerCase(Locale.ROOT)) {
            case "true":
                return true;
            case "false":
                return false;
            default:
                // Boolean.parseBoolean says false to anything that isn't true
                throw new IllegalArgumentException("Neither true nor false: " + str);
        }
    }

    private interface ISettingParser<T> {

        T parse(Type type, String raw);

        String toString(Type type, T value);

        boolean accepts(Type type);
    }

    private enum Parser implements ISettingParser {

        DOUBLE(Double.class, Double::parseDouble),
        BOOLEAN(Boolean.class, SettingsUtil::parseBoolean),
        INTEGER(Integer.class, Integer::parseInt),
        FLOAT(Float.class, Float::parseFloat),
        LONG(Long.class, Long::parseLong),
        STRING(String.class, String::new),
        MIRROR(Mirror.class, Mirror::valueOf, Mirror::name),
        ROTATION(Rotation.class, Rotation::valueOf, Rotation::name),
        COLOR(
                Color.class,
                str -> new Color(Integer.parseInt(str.split(",")[0]), Integer.parseInt(str.split(",")[1]), Integer.parseInt(str.split(",")[2])),
                color -> color.getRed() + "," + color.getGreen() + "," + color.getBlue()
        ),
        VEC3I(
                Vec3i.class,
                str -> new Vec3i(Integer.parseInt(str.split(",")[0]), Integer.parseInt(str.split(",")[1]), Integer.parseInt(str.split(",")[2])),
                vec -> vec.getX() + "," + vec.getY() + "," + vec.getZ()
        ),
        BLOCK(
                Block.class,
                str -> BlockUtils.stringToBlockRequired(str.trim()),
                BlockUtils::blockToString
        ),
        ITEM(
            Item.class,
                str -> BuiltInRegistries.ITEM.get(ResourceLocation.parse(str.trim())).map(Holder.Reference::value).orElse(null),
                item -> BuiltInRegistries.ITEM.getKey(item).toString()
        ),
        LIST() {
            @Override
            public Object parse(Type type, String raw) {
                Type elementType = ((ParameterizedType) type).getActualTypeArguments()[0];
                Parser parser = Parser.getParser(elementType);
                return Stream.of(raw.split(","))
                        .map(s -> parser.parse(elementType, s))
                        .collect(Collectors.toList());
            }

            @Override
            public String toString(Type type, Object value) {
                Type elementType = ((ParameterizedType) type).getActualTypeArguments()[0];
                Parser parser = Parser.getParser(elementType);

                return ((List<?>) value).stream()
                        .map(o -> parser.toString(elementType, o))
                        .collect(Collectors.joining(","));
            }

            @Override
            public boolean accepts(Type type) {
                return List.class.isAssignableFrom(TypeUtils.resolveBaseClass(type));
            }
        },
        MAPPING() {
            @Override
            public Object parse(Type type, String raw) {
                Type keyType = ((ParameterizedType) type).getActualTypeArguments()[0];
                Type valueType = ((ParameterizedType) type).getActualTypeArguments()[1];
                Parser keyParser = Parser.getParser(keyType);
                Parser valueParser = Parser.getParser(valueType);

                return Stream.of(raw.split(",(?=[^,]*->)"))
                        .map(s -> s.split("->"))
                        .collect(Collectors.toMap(s -> keyParser.parse(keyType, s[0]), s -> valueParser.parse(valueType, s[1])));
            }

            @Override
            public String toString(Type type, Object value) {
                Type keyType = ((ParameterizedType) type).getActualTypeArguments()[0];
                Type valueType = ((ParameterizedType) type).getActualTypeArguments()[1];
                Parser keyParser = Parser.getParser(keyType);
                Parser valueParser = Parser.getParser(valueType);

                return ((Map<?, ?>) value).entrySet().stream()
                        .map(o -> keyParser.toString(keyType, o.getKey()) + "->" + valueParser.toString(valueType, o.getValue()))
                        .collect(Collectors.joining(","));
            }

            @Override
            public boolean accepts(Type type) {
                return Map.class.isAssignableFrom(TypeUtils.resolveBaseClass(type));
            }
        };

        private final Class<?> cla$$;
        private final Function<String, Object> parser;
        private final Function<Object, String> toString;

        Parser() {
            this.cla$$ = null;
            this.parser = null;
            this.toString = null;
        }

        <T> Parser(Class<T> cla$$, Function<String, T> parser) {
            this(cla$$, parser, Object::toString);
        }

        <T> Parser(Class<T> cla$$, Function<String, T> parser, Function<T, String> toString) {
            this.cla$$ = cla$$;
            this.parser = parser::apply;
            this.toString = x -> toString.apply((T) x);
        }

        @Override
        public Object parse(Type type, String raw) {
            Object parsed = this.parser.apply(raw);
            Objects.requireNonNull(parsed);
            return parsed;
        }

        @Override
        public String toString(Type type, Object value) {
            return this.toString.apply(value);
        }

        @Override
        public boolean accepts(Type type) {
            return type instanceof Class && this.cla$$.isAssignableFrom((Class) type);
        }

        public static Parser getParser(Type type) {
            return Stream.of(values())
                    .filter(parser -> parser.accepts(type))
                    .findFirst().orElse(null);
        }
    }
}
