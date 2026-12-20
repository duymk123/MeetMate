package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.dto.MinutesContent;

import java.util.List;
import java.util.UUID;

/** MinutesContent trả cho desktop, kèm actionItemIds do server điền từ task-service. Không log (P13). */
public record MinutesContentResponse(String overview,
                                     List<MinutesContent.Topic> topics,
                                     List<MinutesContent.Item> decisions,
                                     List<MinutesContent.OpenIssue> openIssues,
                                     List<UUID> actionItemIds) {

    public static MinutesContentResponse of(MinutesContent content, List<UUID> actionItemIds) {
        return new MinutesContentResponse(content.overview(), content.topics(), content.decisions(),
                content.openIssues(), actionItemIds);
    }

    @Override
    public String toString() {
        return "MinutesContentResponse[topics=" + topics.size() + "]";
    }
}
