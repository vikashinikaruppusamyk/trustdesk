package com.trustdesk.eval;

import com.trustdesk.ai.ChatModel;
import com.trustdesk.common.ApiException;
import com.trustdesk.common.Ids;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class EvalService {

    private final EvalCaseRepository cases;
    private final EvalRunRepository runs;
    private final EvalRunner runner;
    private final ChatModel model;

    /** Starts a run in the background and returns at once; poll {@link #get} for the result. */
    public synchronized EvalRun start() {
        if (runs.existsByStatus(EvalRun.RUNNING)) {
            throw ApiException.conflict("eval_in_progress", "An eval run is already in progress");
        }
        EvalRun run = new EvalRun();
        run.setEvalRunId(Ids.newId("eval_run"));
        run.setStatus(EvalRun.RUNNING);
        run.setProvider(model.providerName());
        run.setModel(model.modelName());
        run.setStartedAt(OffsetDateTime.now());
        run.setTotalCases((int) cases.count());
        runs.save(run);
        runner.run(run.getEvalRunId());
        return run;
    }

    public EvalRun get(String evalRunId) {
        return runs.findById(evalRunId).orElseThrow(() -> ApiException.notFound("Eval run", evalRunId));
    }

    public List<EvalRun> recent() {
        return runs.findTop20ByOrderByStartedAtDesc();
    }

    public List<EvalCase> cases() {
        return cases.findAllByOrderByCaseIdAsc();
    }
}
