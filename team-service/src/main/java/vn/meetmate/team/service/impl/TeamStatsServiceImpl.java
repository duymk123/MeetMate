package vn.meetmate.team.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.team.common.StatsPeriod;
import vn.meetmate.team.dto.response.TeamStatsResponse;
import vn.meetmate.team.repository.TeamStatsQueries;
import vn.meetmate.team.service.TeamStatsService;

import java.time.Clock;
import java.util.Map;

/** MINH-31. Cách đếm ghi ở TeamStatsResponse. */
@Service
public class TeamStatsServiceImpl implements TeamStatsService {
    private final TeamStatsQueries queries;
    private final Clock clock;

    public TeamStatsServiceImpl(TeamStatsQueries queries, Clock clock) {
        this.queries = queries;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public TeamStatsResponse stats(StatsPeriod period) {
        TeamStatsQueries.Counts counts = queries.counts(period.since(clock.instant()));
        double average = counts.totalTeams() == 0 ? 0
                : Math.round(counts.members() * 10.0 / counts.totalTeams()) / 10.0;
        return new TeamStatsResponse(period, counts.totalTeams(), counts.newTeams(), average,
                Map.of("EXTERNAL_API", counts.externalApi(), "INTERNAL", counts.internal()));
    }
}
