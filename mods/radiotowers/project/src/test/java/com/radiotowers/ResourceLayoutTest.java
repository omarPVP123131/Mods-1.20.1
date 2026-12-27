package com.radiotowers;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ResourceLayoutTest {
    private static final String[] LANGS = {"en_us", "es_es", "es_mx"};
    private static final String[] BLOCKS = {
            "radiotowers:antenna_segment",
            "radiotowers:antenna_tip",
            "radiotowers:radio_receiver",
            "radiotowers:radio_speaker",
            "radiotowers:radio_transmitter",
            "radiotowers:signal_repeater",
            "radiotowers:studio_mic"
    };
    private static final String[] RECIPES = {
            "antenna_segment", "antenna_tip", "cassette_tape", "dimensional_synthesizer",
            "portable_radio", "radio_manual", "radio_receiver", "radio_speaker",
            "radio_transmitter", "remote_control", "signal_repeater", "studio_mic"
    };

    @Test
    void patchouliAndGuidemeResourcesUseTheirLoaderPaths() {
        ClassLoader resources = getClass().getClassLoader();
        assertNotNull(resources.getResource("data/radiotowers/patchouli_books/radio_guide/book.json"));
        assertNotNull(resources.getResource("assets/radiotowers/patchouli_books/radio_guide/es_mx/entries/radio_tower.json"));
        assertNotNull(resources.getResource("assets/radiotowers/patchouli_books/radio_guide/es_es/entries/radio_tower.json"));
        assertNotNull(resources.getResource("assets/radiotowers/guideme_guides/radio_guide.json"));
        assertNotNull(resources.getResource("assets/radiotowers/guides/radiotowers/radio_guide/index.md"));
        assertNull(resources.getResource("assets/radiotowers/guideme/index.md"));
    }

    @Test
    void patchouliLocalesExistAndSpanishVariantsAreDistinct() throws IOException {
        ClassLoader resources = getClass().getClassLoader();
        String[] entries = {
                "entries/broadcast_studio.json",
                "entries/cassettes_and_emergency.json",
                "entries/console_and_audio.json",
                "entries/radio_tower.json",
                "entries/repeater_relay.json"
        };
        for (String entry : entries) {
            String base = "assets/radiotowers/patchouli_books/radio_guide/";
            String en = readText(resources, base + "en_us/" + entry);
            String esEs = readText(resources, base + "es_es/" + entry);
            String esMx = readText(resources, base + "es_mx/" + entry);
            assertFalse(en.isBlank(), "Empty en_us " + entry);
            assertNotEquals(esEs, esMx, "es_es must be distinct from es_mx for " + entry);
            assertFalse(en.contains("Mekanism") || en.contains("Immersive Engineering"), "Stale mod reference in " + entry);
            assertFalse(esEs.contains("Mekanism") || esEs.contains("Immersive Engineering"), "Stale mod reference in " + entry);
            assertFalse(esMx.contains("Mekanism") || esMx.contains("Immersive Engineering"), "Stale mod reference in " + entry);
            // en_us should be English prose, not a copy of the Spanish files.
            JsonObject parsedEn = JsonParser.parseString(en).getAsJsonObject();
            String enName = parsedEn.get("name").getAsString();
            assertFalse(enName.contains("Torre") || enName.contains("Repetidor") || enName.contains("Estudio"),
                    "en_us entry still has Spanish name: " + enName);
        }
    }

    @Test
    void remoteControlAndDimensionalSynthesizerAssetsAndRecipesExist() throws IOException {
        ClassLoader resources = getClass().getClassLoader();
        String[] paths = {
                "assets/radiotowers/models/item/remote_control.json",
                "assets/radiotowers/models/item/dimensional_synthesizer.json",
                "assets/radiotowers/textures/item/remote_control.png",
                "assets/radiotowers/textures/item/dimensional_synthesizer.png",
                "data/radiotowers/recipe/remote_control.json",
                "data/radiotowers/recipe/dimensional_synthesizer.json",
                "data/curios/tags/item/belt.json"
        };
        for (String path : paths) {
            assertNotNull(resources.getResource(path), "Missing resource: " + path);
        }

        for (String lang : LANGS) {
            JsonObject obj = readJson(resources, "assets/radiotowers/lang/" + lang + ".json");
            assertTrue(obj.has("item.radiotowers.remote_control"), lang + " missing remote_control");
            assertTrue(obj.has("item.radiotowers.dimensional_synthesizer"), lang + " missing dimensional_synthesizer");
            assertTrue(obj.has("key.radiotowers.open_remote"), lang + " missing open_remote");
        }

        JsonObject synthRecipe = readJson(resources, "data/radiotowers/recipe/dimensional_synthesizer.json");
        String recipeStr = synthRecipe.toString();
        assertTrue(recipeStr.contains("minecraft:nether_star"));
        assertTrue(recipeStr.contains("minecraft:echo_shard"));
        assertTrue(recipeStr.contains("minecraft:netherite_ingot"));
    }

    @Test
    void packageMetadataAndBlockTagsExist() throws IOException {
        ClassLoader resources = getClass().getClassLoader();
        assertNotNull(resources.getResource("icon.png"));
        assertNotNull(resources.getResource("pack.png"));
        assertNotNull(resources.getResource("pack.mcmeta"));

        String modsToml = readText(resources, "META-INF/neoforge.mods.toml");
        assertTrue(modsToml.contains("logoFile=\"icon.png\""), "mods.toml must declare logoFile");
        assertFalse(modsToml.contains("modId=\"jade\""), "jade has no real integration and must not be a dependency");
        assertFalse(modsToml.contains("modId=\"ponder\""), "ponder has no real integration and must not be a dependency");
        assertFalse(modsToml.contains("modId=\"create\""), "create has no real integration and must not be a dependency");
        assertTrue(modsToml.contains("modId=\"emi\""), "EMI info plugin should be declared as optional dependency");

        JsonObject pickaxe = readJson(resources, "data/minecraft/tags/block/mineable/pickaxe.json");
        JsonObject ironTool = readJson(resources, "data/minecraft/tags/block/needs_iron_tool.json");
        Set<String> pickaxeValues = stringSet(pickaxe, "values");
        Set<String> ironValues = stringSet(ironTool, "values");
        for (String block : BLOCKS) {
            assertTrue(pickaxeValues.contains(block), "mineable/pickaxe missing " + block);
            assertTrue(ironValues.contains(block), "needs_iron_tool missing " + block);
        }
    }

    @Test
    void cassetteRecipeIsAffordableAndRecipeAdvancementsExist() throws IOException {
        ClassLoader resources = getClass().getClassLoader();
        JsonObject recipe = readJson(resources, "data/radiotowers/recipe/cassette_tape.json");
        String recipeText = recipe.toString();
        assertEquals("radiotowers:cassette_tape", recipe.getAsJsonObject("result").get("id").getAsString());
        assertTrue(recipeText.contains("minecraft:iron_nugget"));
        assertTrue(recipeText.contains("minecraft:copper_ingot"));
        assertTrue(recipeText.contains("minecraft:redstone"));
        assertFalse(recipeText.contains("black_dye"), "Cassette recipe must not consume 6 black dye");

        for (String name : RECIPES) {
            assertNotNull(resources.getResource("data/radiotowers/recipe/" + name + ".json"), "Missing recipe " + name);
            String advancementPath = "data/radiotowers/advancement/recipes/" + name + ".json";
            JsonObject advancement = readJson(resources, advancementPath);
            assertTrue(advancement.getAsJsonObject("rewards").getAsJsonArray("recipes").toString()
                    .contains("radiotowers:" + name), advancementPath + " does not unlock radiotowers:" + name);
        }
    }

    @Test
    void gameplayAdvancementsExist() throws IOException {
        ClassLoader resources = getClass().getClassLoader();
        String[][] advancements = {
                {"root", "advancements.radiotowers.root"},
                {"first_transmission", "advancements.radiotowers.first_transmission"},
                {"repeater_network", "advancements.radiotowers.repeater_network"},
                {"on_air", "advancements.radiotowers.on_air"}
        };
        for (String[] advancement : advancements) {
            JsonObject json = readJson(resources, "data/radiotowers/advancement/" + advancement[0] + ".json");
            String display = json.getAsJsonObject("display").toString();
            assertTrue(display.contains(advancement[1] + ".title"), advancement[0] + " title key missing");
            assertTrue(display.contains(advancement[1] + ".description"), advancement[0] + " description key missing");
            for (String lang : LANGS) {
                JsonObject translations = readJson(resources, "assets/radiotowers/lang/" + lang + ".json");
                assertTrue(translations.has(advancement[1] + ".title"), lang + " missing " + advancement[1] + ".title");
                assertTrue(translations.has(advancement[1] + ".description"), lang + " missing " + advancement[1] + ".description");
            }
        }
    }

    @Test
    void allLanguageFilesShareCompleteKeys() throws IOException {
        ClassLoader resources = getClass().getClassLoader();
        JsonObject en = readJson(resources, "assets/radiotowers/lang/en_us.json");
        for (String lang : LANGS) {
            JsonObject obj = readJson(resources, "assets/radiotowers/lang/" + lang + ".json");
            assertEquals(en.keySet(), obj.keySet(), lang + " has a different key set than en_us");
            for (String key : obj.keySet()) {
                String value = obj.get(key).getAsString();
                assertFalse(value.isBlank(), lang + " has a blank translation for " + key);
            }
        }

        String[] requiredKeys = {
                "message.radiotowers.error.url.youtube_disabled",
                "message.radiotowers.chat.radio",
                "command.radiotowers.status.header",
                "tooltip.radiotowers.cassette.empty",
                "emi.radiotowers.tower.title",
                "emi.radiotowers.tower.line1",
                "emi.radiotowers.repeater.title",
                "emi.radiotowers.cassette.title",
                "emi.radiotowers.belt.title",
                "screen.radiotowers.manual.page.1.title",
                "screen.radiotowers.manual.page.11.body"
        };
        for (String key : requiredKeys) {
            assertTrue(en.has(key), "en_us missing required key " + key);
        }
        // Manual pages 1..11 must exist in every language.
        for (String lang : LANGS) {
            JsonObject obj = readJson(resources, "assets/radiotowers/lang/" + lang + ".json");
            for (int page = 1; page <= 11; page++) {
                assertTrue(obj.has("screen.radiotowers.manual.page." + page + ".title"),
                        lang + " missing manual page " + page + " title");
                assertTrue(obj.has("screen.radiotowers.manual.page." + page + ".body"),
                        lang + " missing manual page " + page + " body");
            }
        }
    }

    @Test
    void everyStaticTranslationKeyUsedInJavaExistsInAllLanguages() throws IOException {
        Path javaRoot = Path.of("src", "main", "java");
        if (!Files.isDirectory(javaRoot)) return; // Running from a packaged test environment.

        Pattern literal = Pattern.compile("\"((?:message|command|tooltip|screen|emi|advancements)\\.radiotowers\\.[a-z0-9_.]+)\"");
        Set<String> referenced = new HashSet<>();
        try (Stream<Path> files = Files.walk(javaRoot)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher matcher = literal.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    String key = matcher.group(1);
                    if (key.endsWith(".")) continue; // Dynamic suffix assembled at runtime.
                    referenced.add(key);
                }
            }
        }
        assertFalse(referenced.isEmpty(), "Expected to find translation keys in Java sources");

        ClassLoader resources = getClass().getClassLoader();
        for (String lang : LANGS) {
            JsonObject obj = readJson(resources, "assets/radiotowers/lang/" + lang + ".json");
            List<String> missing = new ArrayList<>();
            for (String key : referenced) {
                if (!obj.has(key)) missing.add(key);
            }
            assertTrue(missing.isEmpty(), lang + " missing keys referenced in code: " + missing);
        }
    }

    private static Set<String> stringSet(JsonObject object, String member) {
        Set<String> values = new HashSet<>();
        for (JsonElement element : object.getAsJsonArray(member)) {
            values.add(element.getAsString());
        }
        return values;
    }

    private static String readText(ClassLoader resources, String path) throws IOException {
        try (InputStream in = resources.getResourceAsStream(path)) {
            assertNotNull(in, "Missing resource: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static JsonObject readJson(ClassLoader resources, String path) throws IOException {
        return JsonParser.parseString(readText(resources, path)).getAsJsonObject();
    }
}
