package it.onlynelchilling.ultrasell.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class MessageUtilsTest {

    private final MessageUtils utils = new MessageUtils(null);

    private static List<String> segments(Component root) {
        List<String> out = new ArrayList<>();
        collect(root, Style.empty(), out);
        return out;
    }

    private static void collect(Component component, Style parent, List<String> out) {
        Style effective = component.style().merge(parent, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        if (component instanceof TextComponent text && !text.content().isEmpty()) {
            String color = effective.color() == null ? "none" : effective.color().asHexString();
            boolean bold = effective.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
            out.add(text.content() + "|" + color + "|" + bold);
        }
        for (Component child : component.children()) collect(child, effective, out);
    }

    private List<String> parse(String input) {
        return segments(utils.deserialize(input));
    }

    @Test
    void legacyColorCode() {
        assertEquals(List.of("Verde|#55ff55|false"), parse("&aVerde"));
    }

    @Test
    void uppercaseLegacyCode() {
        assertEquals(List.of("Verde|#55ff55|false"), parse("&AVerde"));
    }

    @Test
    void colorCodeResetsActiveDecorations() {
        assertEquals(List.of("Bold|none|true", "Verde|#55ff55|false"), parse("&lBold&aVerde"));
    }

    @Test
    void resetCodeClearsDecorations() {
        assertEquals(List.of("Bold|none|true", "Plain|none|false"), parse("&lBold&rPlain"));
    }

    @Test
    void ampersandHexCode() {
        assertEquals(List.of("Rosso|#ff0000|false"), parse("&#ff0000Rosso"));
    }

    @Test
    void bungeeHexFormatWithSectionSign() {
        assertEquals(List.of("Oro|#ff0000|false"), parse("§x§f§f§0§0§0§0Oro"));
    }

    @Test
    void bungeeHexFormatWithAmpersand() {
        assertEquals(List.of("Oro|#00ff7f|false"), parse("&x&0&0&f&f&7&fOro"));
    }

    @Test
    void escapedAmpersandStaysLiteral() {
        assertEquals(List.of("&e|none|false"), parse("\\&e"));
    }

    @Test
    void lessThanBeforeDigitIsKeptAsText() {
        assertEquals(List.of("<3 |none|false", "Cuore|#ff5555|false"), parse("<3 &cCuore"));
    }

    @Test
    void ampersandFollowedBySpaceIsNotACode() {
        assertEquals(List.of("Tom & Jerry|none|false"), parse("Tom & Jerry"));
    }

    @Test
    void miniMessageTagsPassThroughUnchanged() {
        String gradient = "<gradient:#ff0000:#00ff00>Hi</gradient>";

        assertEquals(MiniMessage.miniMessage().deserialize(gradient), utils.deserialize(gradient));
    }

    @Test
    void miniMessageAndLegacyCanBeMixed() {
        assertEquals(List.of("Rosso|#ff5555|false", "Verde|#55ff55|false"), parse("<red>Rosso</red>&aVerde"));
    }

    @Test
    void emptyAndNullInputProduceAnEmptyComponent() {
        assertEquals(Component.empty(), utils.deserialize(""));
        assertEquals(Component.empty(), utils.deserialize(null));
    }

    @Test
    void textWithoutCodesIsParsedLikePlainMiniMessage() {
        String text = "<bold>Plain</bold> text";

        assertEquals(MiniMessage.miniMessage().deserialize(text), utils.deserialize(text));
    }

    @Test
    void escapedPlayerInputCannotInjectTagsOrColors() {
        String hostile = "&c<click:run_command:/op me>Boom</click> <red>x";

        Component component = utils.deserialize(utils.escape(hostile));

        assertEquals(List.of(hostile + "|none|false"), segments(component));
        assertFalse(containsClick(component));
    }

    private static boolean containsClick(Component component) {
        if (component.clickEvent() instanceof ClickEvent) return true;
        for (Component child : component.children()) {
            if (containsClick(child)) return true;
        }
        return false;
    }
}
