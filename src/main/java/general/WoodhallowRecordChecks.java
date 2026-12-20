package main.java.general;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Treasure Haul uses its exported score and its own record categories, separate from forage. */
final class WoodhallowRecordChecks {
    private WoodhallowRecordChecks() { }

    static List<String> haul(DRGroupData report, RunRecordAlerts alerts, String time, ChatLog.Run entry) {
        if (!RecordChecker.DEN.equals(report.getActivity()) || !"woodhallow".equals(alerts.run.voyage())) return List.of();
        var station = report.data.get(RecordChecker.HAUL);
        if (station == null) return List.of();
        List<String> lines = new ArrayList<>(), names = new ArrayList<>();
        List<Integer> chests = new ArrayList<>(), scores = new ArrayList<>();
        int[] total = new int[3];
        int score = 0;
        for (DRIndividualData pirate : station.values()) {
            int[] tokens = pirate.getTokens();
            if (tokens == null || tokens.length != 3 || java.util.Arrays.stream(tokens).anyMatch(n -> n < 0)
                    || pirate.getTokenScore() < 0) continue;
            int[] loot = {tokens[2], tokens[1], tokens[0]};
            String name = pirate.getName();
            int ownScore = pirate.getTokenScore();
            names.add(name);
            chests.add(loot[0]);
            scores.add(ownScore);
            for (int i = 0; i < 3; i++) total[i] += loot[i];
            score += ownScore;
            lines.add(alerts.compare(0, VoyageRecords.TH_CHESTS, loot[0], time, List.of(name), loot,
                    Map.of(), List.of(loot[0])));
            lines.add(alerts.compare(0, VoyageRecords.TH_SCORE, ownScore, time, List.of(name), loot,
                    Map.of(), List.of(ownScore)));
        }
        // An incomplete haul cannot establish a shipwide total; individual valid rows still qualify.
        if (names.size() != station.size() || names.isEmpty()) return lines;
        long reportedCrew = report.data.values().stream().flatMap(rows -> rows.keySet().stream())
                .map(name -> name.trim().toLowerCase(java.util.Locale.ROOT)).distinct().count();
        // A champion can spend the entire phase fighting and have no duty report row.
        // Only the matching run's standing messages establish the full crew size.
        if (entry == null || !"woodhallow".equals(entry.voyage) || entry.crewSize < reportedCrew
                || entry.crewSize < 1 || entry.crewSize > VoyageRecords.maxSentCrew("woodhallow")) return lines;
        lines.add(alerts.compare(entry.crewSize, VoyageRecords.TH_CHESTS, total[0], time, names, total, Map.of(), chests));
        lines.add(alerts.compare(entry.crewSize, VoyageRecords.TH_SCORE, score, time, names, total, Map.of(), scores));
        return lines;
    }
}
