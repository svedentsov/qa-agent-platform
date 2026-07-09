package com.svedentsov.qa.orchestration.runtime.trajectory;

/**
 * Хранит компактный набор данных Agent Runtime Trajectory Saved Event, передаваемый внутри контура сохранения траекторий agent runtime.
 */
public record AgentRuntimeTrajectorySavedEvent(AgentRuntimeTrajectory trajectory) {
}
