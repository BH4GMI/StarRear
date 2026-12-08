package io.github.rearnative;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads modular character pack metadata from <hostFilesDir>/rear-native/.
 * Supports optional physics3.json and per-character device-baked motions in <charDir>/baked/.
 */
public final class CharacterPack {
    public static final String DEFAULT_CHARACTER_ID = "anon-live_01";
    private static final String BASE_SUBDIR = "rear-native";
    private static final String CHARACTERS_SUBDIR = "characters";
    private static final String VOICES_SUBDIR = "voices";
    private static final String BACKGROUNDS_SUBDIR = "backgrounds";
    private static final String CONFIG_FILE = "config.json";
    private static final String MANIFEST_FILE = "character.json";
    public static final String BAKED_SUBDIR = "baked";
    public static final String BAKE_META_FILE = "bake_meta.json";

    public static final class BakeInfo {
        public final boolean exists;
        public final int sampleFps;
        public final int motionCount;
        public final long totalBytes;
        public final long bakedAtMs;

        public BakeInfo(boolean exists, int sampleFps, int motionCount, long totalBytes, long bakedAtMs) {
            this.exists = exists;
            this.sampleFps = sampleFps;
            this.motionCount = motionCount;
            this.totalBytes = totalBytes;
            this.bakedAtMs = bakedAtMs;
        }

        public static final BakeInfo NONE = new BakeInfo(false, 0, 0, 0L, 0L);
    }

    public static final class StoryBackground {
        public final String id;
        public final String name;
        public final String file;

        public StoryBackground(String id, String name, String file) {
            this.id = id;
            this.name = name;
            this.file = file;
        }
    }

    public static final class Summary {
        public final String id;
        public final String displayName;
        public final String band;
        public final String memberId;
        public final String memberName;
        public final String outfitName;
        public final String format;
        public final boolean hasPhysics;
        public final boolean hasDeviceBake;
        public final int bakedSampleFps;
        public final int bakedMotionCount;
        public final long bakedBytes;
        public final long bakedAtMs;
        public final int voiceCount;

        public Summary(
                String id,
                String displayName,
                String format,
                boolean hasPhysics,
                boolean hasDeviceBake,
                int bakedSampleFps,
                int bakedMotionCount,
                long bakedBytes,
                long bakedAtMs) {
            this(id, displayName, "MyGO!!!!!", id.split("-")[0], displayName, displayName,
                    format, hasPhysics, hasDeviceBake, bakedSampleFps, bakedMotionCount, bakedBytes, bakedAtMs, 0);
        }

        public Summary(
                String id,
                String displayName,
                String band,
                String memberId,
                String memberName,
                String outfitName,
                String format,
                boolean hasPhysics,
                boolean hasDeviceBake,
                int bakedSampleFps,
                int bakedMotionCount,
                long bakedBytes,
                long bakedAtMs,
                int voiceCount) {
            this.id = id;
            this.displayName = displayName;
            this.band = (band == null || band.isEmpty()) ? "MyGO!!!!!" : band;
            this.memberId = (memberId == null || memberId.isEmpty()) ? id.split("-")[0] : memberId;
            this.memberName = (memberName == null || memberName.isEmpty()) ? this.memberId : memberName;
            this.outfitName = (outfitName == null || outfitName.isEmpty()) ? displayName : outfitName;
            this.format = format;
            this.hasPhysics = hasPhysics;
            this.hasDeviceBake = hasDeviceBake;
            this.bakedSampleFps = bakedSampleFps;
            this.bakedMotionCount = bakedMotionCount;
            this.bakedBytes = bakedBytes;
            this.bakedAtMs = bakedAtMs;
            this.voiceCount = voiceCount;
        }
    }

    public final File baseDir;
    public final int schemaVersion;
    public final String id;
    public final String displayName;
    public final String band;
    public final String memberId;
    public final String memberName;
    public final String outfitName;
    public final String key;
    public final String format;
    public final File mocFile;
    public final File physicsFile;
    public final File bakedDir;
    public final BakeInfo bakeInfo;
    public final List<File> textureFiles;
    public final Map<String, List<File>> baseMotions;
    public final Map<String, List<File>> motions;
    public final Map<String, File> expressions;
    public final List<String> voices;
    public final String chargingVoice;
    public final float displayScale;
    public final float offsetX;
    public final float offsetY;
    public final String idleGroup;
    public final List<String> interactionActions;
    public final Map<String, String> interactionExpressions;

    private CharacterPack(
            File baseDir,
            int schemaVersion,
            String id,
            String displayName,
            String band,
            String memberId,
            String memberName,
            String outfitName,
            String key,
            String format,
            File mocFile,
            File physicsFile,
            File bakedDir,
            BakeInfo bakeInfo,
            List<File> textureFiles,
            Map<String, List<File>> baseMotions,
            Map<String, List<File>> motions,
            Map<String, File> expressions,
            List<String> voices,
            String chargingVoice,
            float displayScale,
            float offsetX,
            float offsetY,
            String idleGroup,
            List<String> interactionActions,
            Map<String, String> interactionExpressions) {
        this.baseDir = baseDir;
        this.schemaVersion = schemaVersion;
        this.id = id;
        this.displayName = displayName;
        this.band = band;
        this.memberId = memberId;
        this.memberName = memberName;
        this.outfitName = outfitName;
        this.key = key;
        this.format = format;
        this.mocFile = mocFile;
        this.physicsFile = physicsFile;
        this.bakedDir = bakedDir;
        this.bakeInfo = bakeInfo;
        this.textureFiles = Collections.unmodifiableList(textureFiles);
        this.baseMotions = Collections.unmodifiableMap(baseMotions);
        this.motions = Collections.unmodifiableMap(motions);
        this.expressions = Collections.unmodifiableMap(expressions);
        this.voices = Collections.unmodifiableList(voices);
        this.chargingVoice = chargingVoice;
        this.displayScale = displayScale;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.idleGroup = idleGroup;
        this.interactionActions = Collections.unmodifiableList(interactionActions);
        this.interactionExpressions = Collections.unmodifiableMap(interactionExpressions);
    }

    public static File getRootDir(Context context) {
        return new File(context.getFilesDir(), BASE_SUBDIR);
    }

    public static File getCharactersDir(Context context) {
        return new File(getRootDir(context), CHARACTERS_SUBDIR);
    }

    public static File getVoicesDir(Context context) {
        return new File(getRootDir(context), VOICES_SUBDIR);
    }

    public static File getBackgroundsDir(Context context) {
        return new File(getRootDir(context), BACKGROUNDS_SUBDIR);
    }

    public static List<StoryBackground> listStoryBackgrounds(Context context) {
        List<StoryBackground> list = new ArrayList<>();
        File bgDir = getBackgroundsDir(context);
        File catalog = new File(bgDir, "backgrounds.json");
        if (!catalog.isFile()) return list;
        try {
            JSONArray arr = new JSONArray(readText(catalog));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                String name = o.optString("name", id);
                String file = o.optString("file", "");
                if (!id.isEmpty() && !file.isEmpty() && new File(bgDir, file).isFile()) {
                    list.add(new StoryBackground(id, name, file));
                }
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static File getBakedDirForFps(File charDir, int sampleFps) {
        int fps = (sampleFps <= 10) ? 10 : (sampleFps <= 20 ? 15 : 30);
        return new File(charDir, BAKED_SUBDIR + "_" + fps);
    }

    public static File resolveBestBakedDir(File charDir, int preferredFps) {
        File preferred = getBakedDirForFps(charDir, preferredFps);
        if (new File(preferred, BAKE_META_FILE).isFile()) {
            return preferred;
        }
        int[] order = new int[]{15, 30, 10};
        for (int fps : order) {
            File candidate = getBakedDirForFps(charDir, fps);
            if (new File(candidate, BAKE_META_FILE).isFile()) {
                return candidate;
            }
        }
        File legacy = new File(charDir, BAKED_SUBDIR);
        if (new File(legacy, BAKE_META_FILE).isFile()) {
            return legacy;
        }
        return preferred;
    }

    public static BakeInfo readBakeInfo(File charDir) {
        int prefFps = DisplayStateHub.getConfig().bakeSampleFps;
        File bakedDir = resolveBestBakedDir(charDir, prefFps);
        File metaFile = new File(bakedDir, BAKE_META_FILE);
        if (!metaFile.isFile()) {
            return BakeInfo.NONE;
        }
        try {
            JSONObject obj = new JSONObject(readText(metaFile));
            return new BakeInfo(
                    true,
                    obj.optInt("sampleFps", 15),
                    obj.optInt("motionCount", 0),
                    obj.optLong("totalBytes", 0L),
                    obj.optLong("bakedAt", 0L)
            );
        } catch (Throwable ignored) {
            return BakeInfo.NONE;
        }
    }

    public static List<Summary> listAvailable(Context context) {
        List<Summary> result = new ArrayList<>();
        File charsDir = getCharactersDir(context);
        File[] children = charsDir.listFiles();
        if (children == null) {
            return result;
        }
        for (File dir : children) {
            if (!dir.isDirectory()) continue;
            File manifest = new File(dir, MANIFEST_FILE);
            if (!manifest.isFile()) continue;
            try {
                JSONObject root = new JSONObject(readText(manifest));
                String id = root.optString("id", dir.getName());
                String displayName = root.optString("displayName", id);
                String band = root.optString("band", "MyGO!!!!!");
                String memberId = root.optString("memberId", id.split("-")[0]);
                String memberName = root.optString("memberName", memberId);
                String outfitName = root.optString("outfitName", displayName);
                String format = root.optString("format", "cubism4");
                String physRel = root.optString("physics", "");
                boolean hasPhysics = !physRel.isEmpty() && new File(dir, physRel).isFile();
                JSONArray vArr = root.optJSONArray("voices");
                int voiceCount = vArr != null ? vArr.length() : 0;
                BakeInfo bake = readBakeInfo(dir);
                result.add(new Summary(
                        id, displayName, band, memberId, memberName, outfitName, format, hasPhysics,
                        bake.exists, bake.sampleFps, bake.motionCount, bake.totalBytes, bake.bakedAtMs, voiceCount));
            } catch (Throwable ignored) {}
        }
        Collections.sort(result, new Comparator<Summary>() {
            @Override
            public int compare(Summary a, Summary b) {
                if (DEFAULT_CHARACTER_ID.equals(a.id) && !DEFAULT_CHARACTER_ID.equals(b.id)) return -1;
                if (DEFAULT_CHARACTER_ID.equals(b.id) && !DEFAULT_CHARACTER_ID.equals(a.id)) return 1;
                return a.id.compareTo(b.id);
            }
        });
        return result;
    }

    public static String serializeSummaries(List<Summary> list) {
        JSONArray arr = new JSONArray();
        for (Summary s : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("displayName", s.displayName);
                o.put("band", s.band);
                o.put("memberId", s.memberId);
                o.put("memberName", s.memberName);
                o.put("outfitName", s.outfitName);
                o.put("format", s.format);
                o.put("hasPhysics", s.hasPhysics);
                o.put("hasDeviceBake", s.hasDeviceBake);
                o.put("bakedSampleFps", s.bakedSampleFps);
                o.put("bakedMotionCount", s.bakedMotionCount);
                o.put("bakedBytes", s.bakedBytes);
                o.put("bakedAtMs", s.bakedAtMs);
                o.put("voiceCount", s.voiceCount);
                arr.put(o);
            } catch (Throwable ignored) {}
        }
        return arr.toString();
    }

    public static List<Summary> parseSummaries(String json) {
        List<Summary> list = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return list;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                if (id.isEmpty()) continue;
                list.add(new Summary(
                        id,
                        o.optString("displayName", id),
                        o.optString("band", "MyGO!!!!!"),
                        o.optString("memberId", id.split("-")[0]),
                        o.optString("memberName", o.optString("displayName", id)),
                        o.optString("outfitName", o.optString("displayName", id)),
                        o.optString("format", "cubism4"),
                        o.optBoolean("hasPhysics", false),
                        o.optBoolean("hasDeviceBake", false),
                        o.optInt("bakedSampleFps", 0),
                        o.optInt("bakedMotionCount", 0),
                        o.optLong("bakedBytes", 0L),
                        o.optLong("bakedAtMs", 0L),
                        o.optInt("voiceCount", 0)));
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static String resolveActiveCharacterId(Context context) {
        File configFile = new File(getRootDir(context), CONFIG_FILE);
        if (!configFile.isFile()) {
            return DEFAULT_CHARACTER_ID;
        }
        try {
            JSONObject obj = new JSONObject(readText(configFile));
            String active = obj.optString("activeCharacter", "").trim();
            return active.isEmpty() ? DEFAULT_CHARACTER_ID : active;
        } catch (Throwable ignored) {
            return DEFAULT_CHARACTER_ID;
        }
    }

    public static CharacterPack loadById(Context context, String id) throws Exception {
        String safeId = (id == null || id.trim().isEmpty()) ? DEFAULT_CHARACTER_ID : id.trim();
        File charDir = new File(getCharactersDir(context), safeId);
        if (!new File(charDir, MANIFEST_FILE).isFile() && !DEFAULT_CHARACTER_ID.equals(safeId)) {
            charDir = new File(getCharactersDir(context), DEFAULT_CHARACTER_ID);
        }
        return loadFromDir(charDir);
    }

    public static CharacterPack loadFromDir(File charDir) throws Exception {
        File manifestFile = new File(charDir, MANIFEST_FILE);
        if (!manifestFile.isFile()) {
            throw new IOException("Missing character manifest: " + manifestFile);
        }
        JSONObject root = new JSONObject(readText(manifestFile));

        int schemaVersion = root.optInt("schemaVersion", 1);
        String id = root.optString("id", charDir.getName());
        String displayName = root.optString("displayName", id);
        String band = root.optString("band", "MyGO!!!!!");
        String memberId = root.optString("memberId", id.split("-")[0]);
        String memberName = root.optString("memberName", memberId);
        String outfitName = root.optString("outfitName", displayName);
        String key = root.optString("key", id);
        String format = root.optString("format", "cubism4");
        File mocFile = new File(charDir, root.getString("moc"));

        String physRel = root.optString("physics", "");
        File physicsFile = physRel.isEmpty() ? null : new File(charDir, physRel);
        if (physicsFile != null && !physicsFile.isFile()) {
            physicsFile = null;
        }

        int prefFps = DisplayStateHub.getConfig().bakeSampleFps;
        File bakedDir = resolveBestBakedDir(charDir, prefFps);
        BakeInfo bakeInfo = readBakeInfo(charDir);

        List<File> textures = new ArrayList<>();
        File bakedTexDir = new File(charDir, "baked_textures");
        JSONArray texArr = root.optJSONArray("textures");
        if (texArr != null) {
            for (int i = 0; i < texArr.length(); i++) {
                File orig = new File(charDir, texArr.getString(i));
                File bakedTex = new File(bakedTexDir, orig.getName() + ".webp");
                textures.add(bakedTex.isFile() ? bakedTex : orig);
            }
        }

        Map<String, List<File>> baseMotions = new LinkedHashMap<>();
        Map<String, List<File>> effectiveMotions = new LinkedHashMap<>();
        JSONObject motionsObj = root.optJSONObject("motions");
        if (motionsObj != null) {
            JSONArray names = motionsObj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String group = names.getString(i);
                    JSONArray arr = motionsObj.optJSONArray(group);
                    if (arr == null) continue;
                    List<File> baseFiles = new ArrayList<>();
                    List<File> effFiles = new ArrayList<>();
                    for (int j = 0; j < arr.length(); j++) {
                        String rel = arr.getString(j);
                        File baseF = new File(charDir, rel);
                        baseFiles.add(baseF);
                        File bakedF = new File(bakedDir, rel);
                        effFiles.add(bakedF.isFile() ? bakedF : baseF);
                    }
                    if (!baseFiles.isEmpty()) {
                        baseMotions.put(group, Collections.unmodifiableList(baseFiles));
                        effectiveMotions.put(group, Collections.unmodifiableList(effFiles));
                    }
                }
            }
        }

        Map<String, File> expressions = new LinkedHashMap<>();
        JSONObject exprObj = root.optJSONObject("expressions");
        if (exprObj != null) {
            JSONArray names = exprObj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String name = names.getString(i);
                    String rel = exprObj.optString(name, "");
                    if (!rel.isEmpty()) {
                        expressions.put(name, new File(charDir, rel));
                    }
                }
            }
        }

        List<String> voices = new ArrayList<>();
        JSONArray voiceArr = root.optJSONArray("voices");
        if (voiceArr != null) {
            for (int i = 0; i < voiceArr.length(); i++) {
                String v = voiceArr.optString(i, "");
                if (!v.isEmpty()) voices.add(v);
            }
        }
        String chargingVoice = root.optString("chargingVoice", "");

        float displayScale = (float) root.optDouble("displayScale", 1.89);
        float offsetX = (float) root.optDouble("offsetX", 0.0);
        float offsetY = (float) root.optDouble("offsetY", -0.42);
        String idleGroup = root.optString("idleGroup", "");

        List<String> interactionActions = new ArrayList<>();
        JSONArray actArr = root.optJSONArray("interactionActions");
        if (actArr != null) {
            for (int i = 0; i < actArr.length(); i++) {
                interactionActions.add(actArr.getString(i));
            }
        }

        Map<String, String> interactionExpressions = new LinkedHashMap<>();
        JSONObject intExprObj = root.optJSONObject("interactionExpressions");
        if (intExprObj != null) {
            JSONArray names = intExprObj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String act = names.getString(i);
                    interactionExpressions.put(act, intExprObj.optString(act, ""));
                }
            }
        }

        return new CharacterPack(
                charDir,
                schemaVersion,
                id,
                displayName,
                band,
                memberId,
                memberName,
                outfitName,
                key,
                format,
                mocFile,
                physicsFile,
                bakedDir,
                bakeInfo,
                textures,
                baseMotions,
                effectiveMotions,
                expressions,
                voices,
                chargingVoice,
                displayScale,
                offsetX,
                offsetY,
                idleGroup,
                interactionActions,
                interactionExpressions);
    }

    private static String readText(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
