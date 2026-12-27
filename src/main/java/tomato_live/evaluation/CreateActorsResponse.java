package tomato_live.evaluation;

import java.util.List;

public record CreateActorsResponse(List<ActorSummary> riders,
                                   List<ActorSummary> restaurants,
                                   List<ActorSummary> customers) {
}
