package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FullHoldRecordsTest {
    @TempDir Path folder;
    private static final LocalDateTime ARRIVAL = LocalDateTime.of(2026, 12, 30, 12, 0);

    private ChatLog.Run run(String voyage) {
        ChatLog.Run run = new ChatLog.Run();
        run.voyage = voyage;
        run.arrivedAt = ARRIVAL;
        run.crewSize = 2;
        run.pirates.addAll(List.of("Alice", "Bob"));
        return run;
    }

    private VoyageRecords records() throws Exception {
        Files.writeString(folder.resolve(VoyageRecords.RECORDS), """
                [{"voyage":"woodhallow","ocean":"emerald","crewSize":2,"kind":"chests","value":1},
                 {"voyage":"woodhallow","ocean":"emerald","crewSize":2,"kind":"score","value":1}]
                """);
        return new VoyageRecords(folder);
    }

    @ParameterizedTest
    @CsvSource({"woodhallow,wolf boxes,lunar lockers,dire chests", "cursedIsles,bone boxes,fetish jars,cursed chests",
            "vampireLairs,blood boxes,nocturnal lockers,immortal chests"})
    void separateAndCombinedMessagesKeepTheSameEarnedTotalsInEveryLoadingOrder(String voyage, String small, String medium, String large) throws Exception {
        for (boolean combined : new boolean[]{false, true}) {
          for (int[] order : new int[][]{{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}}) {
            ChatLog.Run run = run(voyage);
            String[] sizes = {small, medium, large};
            int[] kept = {5, 3, 1};
            String[] abandoned = {"1,000", "2", "1"};
            List<String> messages = new java.util.ArrayList<>();
            for (int position = 0; position < order.length; position++) {
                int tier = order[position];
                String taken = "Ye have taken aboard " + kept[tier] + " " + sizes[tier] + "!";
                long at = 1000L * (position + 1);
                if (combined) {
                    String message = taken + " " + abandoned[tier] + (tier == 2 ? " was" : " were") + " abandoned as the booty is full!";
                    messages.add(message);
                    run.observe(message, at);
                } else {
                    String message = "Ye abandoned " + abandoned[tier] + " " + sizes[tier] + " as the booty is full!";
                    messages.add(message);
                    messages.add(taken);
                    run.observe(message, at - 1);
                    run.observe(taken, at);
                }
            }
            assertArrayEquals(new int[]{1, 3, 5}, run.tiers);
            assertArrayEquals(new int[]{1, 2, 1000}, run.abandonedTiers);
            assertArrayEquals(new int[]{2, 5, 1005}, run.recordTiers());
            assertFalse(run.cargoSettled(7999));
            assertTrue(run.cargoSettled(8000));
            ChatLog.Run copy = run.copy();
            assertArrayEquals(run.recordTiers(), copy.recordTiers());
            copy.abandonedTiers[2]++;
            assertEquals(1000, run.abandonedTiers[2], "copies must not share cargo arrays");
            String arrival = switch (voyage) {
                case "woodhallow" -> StationClock.ARRIVAL;
                case "cursedIsles" -> "Ye land on the island, but an angry mob of its inhabitants stands between ye and yer rightful plunderin'!";
                default -> "Welcome to the vampire sanctum.";
            };
            StringBuilder chat = new StringBuilder("====== 2026/12/30 ======\n[12:00:00] " + arrival + "\n");
            for (String message : messages) chat.append("[12:10:00] ").append(message).append('\n');
            chat.append("[12:11:00] The crew opens 9 chests and finds 1 item and 100 pieces of eight.\n");
            Path log = Files.writeString(folder.resolve("loading-order.txt"), chat);
            ChatLog.Run saved = ChatLog.latestBooty(log).runs.get(0);
            assertArrayEquals(run.tiers, saved.tiers);
            assertArrayEquals(run.abandonedTiers, saved.abandonedTiers);
            assertArrayEquals(run.recordTiers(), saved.recordTiers());
          }
        }
    }

    @Test
    void entirelyAbandonedCargoCanSetOverallRecords() throws Exception {
        ChatLog.Run run = run("woodhallow");
        run.observe("Ye abandoned 2 wolf boxes as the booty is full!", 1000);
        run.observe("Ye abandoned 1 lunar locker as the booty is full!", 2000);
        run.observe("Ye abandoned 4 dire chests as the booty is full!", 3000);
        assertArrayEquals(new int[3], run.tiers);
        assertTrue(run.finished() && run.cargoSettled(8000));
        VoyageRecords records = records();
        String result = records.check(run, "emerald", Map.of());
        assertTrue(result.contains("most dire chests: 4"), result);
        assertTrue(result.contains("best score: 16"), result);
        assertTrue(records.claimData().contains("\"loot\":[2,1,4]"));
    }

    @Test
    void savedLogsKeepRetainedCargoSeparateAndAttributeAbandonedChestsToTheirOwnEntry() throws Exception {
        Path log = Files.writeString(folder.resolve("chat.txt"), """
                ====== 2026/12/30 ======
                [12:00:00] Hark the dread howlin'! 'Tis Woodhallow Isle, realm o' the wolf-folk!
                [12:02:00] Game over.  Winners: Alice, Bob.
                [12:02:00] 2 o' 2 still standin'! To yer stations!
                [12:10:00] Ye abandoned 1,000 wolf boxes as the booty is full!
                [12:10:01] Ye have taken aboard 5 wolf boxes!
                [12:10:02] Ye have taken aboard 3 lunar lockers! 2 were abandoned as the booty is full!
                [12:10:03] Ye have taken aboard 1 dire chest! 1 was abandoned as the booty is full!
                [12:20:00] Hark the dread howlin'! 'Tis Woodhallow Isle, realm o' the wolf-folk!
                [12:22:00] Game over.  Winners: Alice, Bob.
                [12:22:00] 2 o' 2 still standin'! To yer stations!
                [12:30:00] Ye have taken aboard 2 dire chests!
                [12:31:00] The crew opens 11 chests and finds 1 item and 100 pieces of eight.
                """);
        ChatLog.Segment segment = ChatLog.latestBooty(log);
        assertEquals(Map.of("wolf boxes", 5, "lunar lockers", 3, "dire chest", 1, "dire chests", 2), segment.takenAboard);
        assertEquals(Map.of("wolf boxes", 1000, "lunar lockers", 2, "dire chest", 1), segment.abandoned);
        assertEquals(2, segment.runs.size());
        assertArrayEquals(new int[]{1, 3, 5}, segment.runs.get(0).tiers);
        assertArrayEquals(new int[]{2, 5, 1005}, segment.runs.get(0).recordTiers());
        assertArrayEquals(new int[]{2, 0, 0}, segment.runs.get(1).recordTiers());
        assertNull(BootyExporter.chestGap(segment), "abandoned loot must not count as unopened retained cargo");
        VoyageRecords records = records();
        assertTrue(records.check(segment.runs.get(0), "emerald", Map.of()).contains("best score: 1021"));
        assertTrue(records.claimData().contains("\"loot\":[1005,5,2]"));
        BootyDivision division = new BootyDivision();
        division.game = new GameLog.Info();
        division.game.pirate = "Alice";
        division.game.ocean = "Emerald";
        division.chat = segment;
        String json = division.toJson();
        assertTrue(json.contains("\"chests_taken_aboard\":[1,3,5]"), json);
        assertTrue(json.contains("\"chests_abandoned_hold_full\":[1,2,1000]"), json);
        assertTrue(json.contains("\"chests_earned\":[2,5,1005]"), json);
        assertTrue(json.contains("\"abandoned_hold_full\":{\"wolf boxes\":1000,\"lunar lockers\":2,\"dire chest\":1}"), json);
    }

    @Test
    void scanContributionsIncludeBothForageAndThAndMustMatchAllEarnedTiers() throws Exception {
        ChatLog.Run run = run("woodhallow");
        run.tiers[0] = 4;
        run.tiers[1] = 5;
        run.abandonedTiers[2] = 20;
        Path file = Files.writeString(folder.resolve("run.jsonl"), """
                {"voyage":"woodhallow","scanned_at":"2026-12-30T12:01","rows":[{"station":"Foraging","pirate":"Alice","tokens":[20,5,2]}]}
                {"voyage":"woodhallow","scanned_at":"2026-12-30T12:02","rows":[{"station":"Treasure Haul","pirate":"Bob","tokens":[0,0,2]}]}
                """);
        Map<String, int[]> shares = RunLog.pirateLoot(List.of(file), run, ARRIVAL.plusMinutes(3));
        assertArrayEquals(new int[]{2, 5, 20}, shares.get("Alice"));
        assertArrayEquals(new int[]{2, 0, 0}, shares.get("Bob"));
        assertFalse(RunLog.lootEvidence(List.of(file), run, ARRIVAL.plusMinutes(3)).topTierOnly(), "top-tier-only TH is not a forage caveat");
        assertTrue(records().check(run, "emerald", shares).contains("best score: 42"));
        run.abandonedTiers[2]++;
        assertTrue(RunLog.pirateLoot(List.of(file), run, ARRIVAL.plusMinutes(3)).isEmpty());
    }

    @Test
    void lairRoundVerificationIncludesHoldFullChests() {
        StationClock clock = new StationClock();
        clock.message("Welcome to the vampire sanctum.", 1000);
        clock.message("Ye hear the sound of rustling in coffins.", 2000);
        clock.message("Ye have taken aboard 0 blood boxes! 5 were abandoned as the booty is full!", 18000);
        clock.message("Ye abandoned 2 nocturnal lockers as the booty is full!", 18001);
        clock.message("Ye have taken aboard 3 immortal chests!", 18002);
        DRGroupData report = new DRGroupData();
        report.setActivity(RecordChecker.LAIR);
        report.setLairRound(1000, 17000);
        report.put("Treasure Haul", "Alice", "Incredible", new int[]{5, 2, 3}, 10);
        var entry = clock.lairEntry(1000);
        assertArrayEquals(new int[]{3, 2, 5}, entry.haul());
        assertEquals(List.of(report), LairRecordChecks.verifiedRounds(List.of(report), entry));
    }

    @Test
    void unrelatedVoyageCargoAndPlayerQuotesCannotAddAbandonedChests() {
        ChatLog.Run run = run("woodhallow");
        run.observe("Ye abandoned 20 blood boxes as the booty is full!", 1000);
        run.observe("Bob says, \"Ye have taken aboard 0 wolf boxes! 20 were abandoned as the booty is full!\"", 2000);
        assertArrayEquals(new int[3], run.recordTiers());
        assertFalse(run.finished());
    }
}
