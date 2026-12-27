package me.stormgrizli.stormcoreplugin.dialog.step;

import me.stormgrizli.stormcoreplugin.dialog.AdvanceMode;
import me.stormgrizli.stormcoreplugin.dialog.Visibility;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcWalker;
import net.kyori.adventure.text.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Makes an NPC walk one of its routes, optionally talking on the way.
 *
 * @param npc            internal id of the NPC that walks; blank = whoever is speaking right now
 * @param route          route name on that NPC (NPC menu › Walking › Routes)
 * @param waitForArrival true = the dialog continues only once the NPC has arrived
 *                       (after the walking lines, if any); false = it moves on right away
 * @param endMode        what the NPC does at the end of the route
 * @param lines          messages said while walking (they advance on their own)
 * @param clickAfterArrival true = once arrived the dialog waits for a click on the NPC;
 *                       false = it goes on by itself (the old behaviour)
 * @param waitForPlayer  true = after arriving, a player who fell behind doesn't lose the talk:
 *                       it isn't ended by distance, and (without click) goes on once they catch up
 */
public record WalkStep(String npc, String route, boolean waitForArrival, NpcWalker.EndMode endMode,
                       List<MessageStep> lines, boolean clickAfterArrival, boolean waitForPlayer) implements SequenceStep {

    public static final int MAX_LINES = 18;

    public WalkStep {
        npc = npc == null ? "" : npc.trim().toLowerCase();
        Objects.requireNonNull(route, "route must not be null");
        route = route.trim().toLowerCase();
        Objects.requireNonNull(endMode, "endMode must not be null");
        lines = List.copyOf(lines == null ? List.of() : lines);
    }

    public WalkStep(final String npc, final String route, final boolean waitForArrival, final NpcWalker.EndMode endMode) {
        this(npc, route, waitForArrival, endMode, List.of(), true, true);
    }

    public WalkStep(final String npc, final String route, final boolean waitForArrival, final NpcWalker.EndMode endMode,
                    final List<MessageStep> lines) {
        this(npc, route, waitForArrival, endMode, lines, true, true);
    }

    /** A line said while walking: auto-advancing, so the talk flows without clicking the moving NPC. */
    public static MessageStep newLine(final Component text) {
        return new MessageStep(text, "none", Duration.ofMillis(1500), Duration.ofMillis(2500),
                Visibility.SELF, 10.0, AdvanceMode.AUTO, Duration.ZERO, ClickBehavior.REVEAL);
    }

    public WalkStep withNpc(final String newNpc) {
        return new WalkStep(newNpc, route, waitForArrival, endMode, lines, clickAfterArrival, waitForPlayer);
    }

    public WalkStep withRoute(final String newRoute) {
        return new WalkStep(npc, newRoute, waitForArrival, endMode, lines, clickAfterArrival, waitForPlayer);
    }

    public WalkStep withWait(final boolean wait) {
        return new WalkStep(npc, route, wait, endMode, lines, clickAfterArrival, waitForPlayer);
    }

    public WalkStep withEndMode(final NpcWalker.EndMode newEnd) {
        return new WalkStep(npc, route, waitForArrival, newEnd, lines, clickAfterArrival, waitForPlayer);
    }

    public WalkStep withLines(final List<MessageStep> newLines) {
        return new WalkStep(npc, route, waitForArrival, endMode, newLines, clickAfterArrival, waitForPlayer);
    }

    public WalkStep withClickAfterArrival(final boolean click) {
        return new WalkStep(npc, route, waitForArrival, endMode, lines, click, waitForPlayer);
    }

    public WalkStep withWaitForPlayer(final boolean wait) {
        return new WalkStep(npc, route, waitForArrival, endMode, lines, clickAfterArrival, wait);
    }

    /**
     * What actually runs: without lines the step itself; with lines
     * "start walking (don't wait) → lines → wait for arrival (if waitForArrival)".
     */
    public List<SequenceStep> expand() {
        if (lines.isEmpty()) {
            return List.of(this);
        }
        final List<SequenceStep> out = new ArrayList<>();
        out.add(new WalkStep(npc, route, false, endMode, List.of(), clickAfterArrival, waitForPlayer));
        lines.forEach(line -> out.add(new WalkLineStep(line)));
        if (waitForArrival) {
            out.add(new WaitForWalkStep(npc, clickAfterArrival, waitForPlayer));
        }
        return out;
    }

    @Override
    public String type() {
        return "walk";
    }

    @Override
    public String summary() {
        return "Walk " + (npc.isEmpty() ? "speaker" : npc) + ": " + route
                + (lines.isEmpty() ? "" : " +" + lines.size() + " line" + (lines.size() == 1 ? "" : "s"));
    }

    @Override
    public Map<String, Object> serializeParams() {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("npc", npc);
        params.put("route", route);
        params.put("wait", waitForArrival);
        params.put("end", endMode.name());
        params.put("click-after", clickAfterArrival);
        params.put("wait-for-player", waitForPlayer);
        if (!lines.isEmpty()) {
            params.put("lines", lines.stream().map(StepSerializer::serialize).toList());
        }
        return params;
    }
}
