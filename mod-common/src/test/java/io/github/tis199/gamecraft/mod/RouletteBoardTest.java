package io.github.tis199.gamecraft.mod;

import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.mod.board2d.Rhea2DBoardEngine;
import io.github.tis199.gamecraft.mod.board2d.RouletteBoard;
import io.github.tis199.gamecraft.mod.config.RouletteSetup;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class RouletteBoardTest {
    @Test
    void rendersLiveActionsAndKeepsTheClickRegionsWithinTheFelt() {
        UUID id = UUID.randomUUID();
        List<String> targets = new ArrayList<>(IntStream.rangeClosed(0, 36).mapToObj(i -> "n" + i).toList());
        targets.addAll(List.of("low", "even", "red", "black", "odd", "high", "d1", "d2", "d3", "c1", "c2", "c3"));
        List<RouletteBoard.Option> actions = targets.stream()
                .map(target -> new RouletteBoard.Option("r:4:bet:" + target, target, List.of("Wager 10 chips")))
                .toList();
        for (String target : targets) {
            var region = RouletteBoard.bet(target);
            assertEquals("r:4:bet:" + target, RouletteBoard.choiceAt(actions, region.centerX(), region.centerZ()));
            assertTrue(Math.abs(region.centerX()) < 1.3125);
            assertTrue(Math.abs(region.centerZ()) < 1.3125);
        }
        assertNull(RouletteBoard.choiceAt(actions, RouletteBoard.WHEEL_X, RouletteBoard.WHEEL_Z));
        List<MenuOption> options = new ArrayList<>();
        options.add(new MenuOption("status", "Betting", List.of("Round 1/5")));
        actions.forEach(option -> options.add(new MenuOption(option.id(), option.title(), option.lines())));
        var board = Rhea2DBoardEngine.render(id, "roulette", "Betting", options, "roulette", true, true, "");
        assertEquals(49, board.boardRows().stream().flatMap(List::stream).filter(span -> span.clickCommand() != null).count());
        var waiting = Rhea2DBoardEngine.render(id, "roulette", "Dealer is spinning", options, "roulette", false, true, "");
        assertTrue(waiting.boardRows().isEmpty());
    }

    @Test
    void wheelFinishesAtTheSamePocketInTheSpinAndResultSnapshots() {
        var animation = new RouletteBoard.WheelAnimation();
        UUID id = UUID.randomUUID();
        var start = animation.frame(id, "1:32:2800", 100);
        var finish = animation.frame(id, "1:32:2800", 2900);
        var settled = animation.frame(id, "1:32:0", 3000);
        assertNotEquals(start, finish);
        assertEquals(finish, settled);
        assertTrue(finish.ballX() > RouletteBoard.WHEEL_X);
        assertTrue(finish.ballZ() > RouletteBoard.WHEEL_Z);
    }

    @Test
    void launchSettingsKeepServerDefaultsAndMapSparseHumanSeats() {
        String token = "roulette:10:2500:25:500:30:outside:bold:true";
        Map<String, String> settings = RouletteSetup.fromCommandToken(token);
        assertEquals("10", settings.get("roulette-rounds"));
        assertEquals("outside", settings.get("roulette-bet-types"));
        assertTrue(RouletteSetup.fillsBots("roulette", settings));
        assertFalse(RouletteSetup.fillsBots("blackjack", settings));
        assertEquals("1,3", RouletteSetup.humanSeatOrder(Arrays.asList(null, UUID.randomUUID(), null, UUID.randomUUID())));
        assertEquals(Map.of("roulette-bot-fill", "false"),
                RouletteSetup.fromCommandToken("roulette:default:default:default:default:default:default:default:false"));
    }

    @Test
    void hotbarFiltersRouletteBetTargetsAndMapsActionModels() {
        assertFalse(io.github.tis199.gamecraft.mod.session.ModSessionManager.isHotbarAction("r:3:bet:n0"));
        assertFalse(io.github.tis199.gamecraft.mod.session.ModSessionManager.isHotbarAction("r:3:bet:red"));
        assertTrue(io.github.tis199.gamecraft.mod.session.ModSessionManager.isHotbarAction("r:3:confirm"));
        assertTrue(io.github.tis199.gamecraft.mod.session.ModSessionManager.isHotbarAction("r:3:undo"));
        assertTrue(io.github.tis199.gamecraft.mod.session.ModSessionManager.isHotbarAction("r:3:chip:25"));

        assertEquals("action-end",
                io.github.tis199.gamecraft.mod.session.ModSessionManager.controlModel("roulette", "r:3:confirm", false));
        assertEquals("action-cancel",
                io.github.tis199.gamecraft.mod.session.ModSessionManager.controlModel("roulette", "r:3:undo", false));
        assertEquals("blackjack-chip-25",
                io.github.tis199.gamecraft.mod.session.ModSessionManager.controlModel("roulette", "r:3:chip:25", false));
        assertEquals("gamecraft-control",
                io.github.tis199.gamecraft.mod.session.ModSessionManager.controlModel("roulette", "r:3:chip:5", false));
    }
}
