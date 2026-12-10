package com.trustdesk.seed;

import com.trustdesk.action.ToolDefinition;
import com.trustdesk.action.ToolDefinitionRepository;
import com.trustdesk.common.Json;
import com.trustdesk.config.TrustDeskProperties;
import com.trustdesk.customer.Customer;
import com.trustdesk.customer.CustomerOrder;
import com.trustdesk.customer.CustomerRepository;
import com.trustdesk.customer.OrderRepository;
import com.trustdesk.eval.EvalCase;
import com.trustdesk.eval.EvalCaseRepository;
import com.trustdesk.eval.EvalRun;
import com.trustdesk.eval.EvalRunRepository;
import com.trustdesk.knowledge.KnowledgeService;
import com.trustdesk.ticket.Ticket;
import com.trustdesk.ticket.TicketLabel;
import com.trustdesk.ticket.TicketLabelRepository;
import com.trustdesk.ticket.TicketRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Loads the canonical seed files from {@code trustdesk.data-dir} on first start (when the database is empty).
 * IDs are kept exactly as in the files.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataSeeder implements ApplicationRunner {

    private final TrustDeskProperties props;
    private final CustomerRepository customers;
    private final OrderRepository orders;
    private final TicketRepository tickets;
    private final TicketLabelRepository labels;
    private final ToolDefinitionRepository tools;
    private final EvalCaseRepository evalCases;
    private final EvalRunRepository evalRuns;
    private final KnowledgeService knowledge;

    record CustomerSeed(String customerId, String name, String email, String tier, String country,
                        LocalDate createdAt, boolean verified, List<String> tags) {}

    record OrderSeed(String orderId, String customerId, String status, LocalDate placedAt, LocalDate deliveredAt,
                     LocalDate eligibleReturnUntil, BigDecimal total, String currency, String paymentStatus,
                     String trackingNumber, JsonNode items) {}

    record TicketSeed(String ticketId, String customerId, String orderId, String channel, String subject, String body,
                      OffsetDateTime createdAt, String status, String expectedCategory, String expectedPriority,
                      String expectedSentiment, Boolean expectedEscalation, List<String> expectedActions) {}

    record ToolSeed(String toolName, String description, String riskLevel, boolean requiresHumanApproval,
                    List<String> allowedCategories, List<String> requiredFields, BigDecimal maxAmountInr) {}

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        failInterruptedEvalRuns();
        if (!props.seedOnStartup()) {
            return;
        }
        if (customers.count() > 0) {
            log.info("Seed data already present; skipping load");
            return;
        }
        Path dir = Path.of(props.dataDir());
        log.info("Loading seed data from {}", dir.toAbsolutePath());
        for (CustomerSeed s : readArray(dir.resolve("customers.json"), CustomerSeed[].class)) {
            Customer c = new Customer();
            c.setCustomerId(s.customerId());
            c.setName(s.name());
            c.setEmail(s.email());
            c.setTier(s.tier());
            c.setCountry(s.country());
            c.setCreatedAt(s.createdAt());
            c.setVerified(s.verified());
            c.setTags(s.tags() == null ? List.of() : s.tags());
            customers.save(c);
        }
        for (OrderSeed s : readArray(dir.resolve("orders.json"), OrderSeed[].class)) {
            CustomerOrder o = new CustomerOrder();
            o.setOrderId(s.orderId());
            o.setCustomerId(s.customerId());
            o.setStatus(s.status());
            o.setPlacedAt(s.placedAt());
            o.setDeliveredAt(s.deliveredAt());
            o.setEligibleReturnUntil(s.eligibleReturnUntil());
            o.setTotal(s.total());
            o.setCurrency(s.currency());
            o.setPaymentStatus(s.paymentStatus());
            o.setTrackingNumber(s.trackingNumber());
            o.setItems(s.items());
            orders.save(o);
        }
        customers.flush();
        orders.flush();
        for (TicketSeed s : readArray(dir.resolve("tickets.json"), TicketSeed[].class)) {
            Ticket t = new Ticket();
            t.setTicketId(s.ticketId());
            t.setCustomerId(s.customerId());
            t.setOrderId(s.orderId());
            t.setChannel(s.channel());
            t.setSubject(s.subject());
            t.setBody(s.body());
            t.setCreatedAt(s.createdAt());
            t.setStatus(s.status());
            tickets.save(t);

            TicketLabel l = new TicketLabel();
            l.setTicketId(s.ticketId());
            l.setExpectedCategory(s.expectedCategory());
            l.setExpectedPriority(s.expectedPriority());
            l.setExpectedSentiment(s.expectedSentiment());
            l.setExpectedEscalation(s.expectedEscalation());
            l.setExpectedActions(s.expectedActions() == null ? List.of() : s.expectedActions());
            labels.save(l);
        }
        for (ToolSeed s : readArray(dir.resolve("tool_actions.json"), ToolSeed[].class)) {
            ToolDefinition d = new ToolDefinition();
            d.setToolName(s.toolName());
            d.setDescription(s.description());
            d.setRiskLevel(s.riskLevel());
            d.setRequiresHumanApproval(s.requiresHumanApproval());
            d.setAllowedCategories(s.allowedCategories());
            d.setRequiredFields(s.requiredFields());
            d.setMaxAmountInr(s.maxAmountInr());
            tools.save(d);
        }
        tickets.flush();
        loadEvalCases(dir.resolve(props.eval().casesFile()));
        loadKnowledgeBase(dir.resolve("knowledge_base"));
        log.info("Seeded {} customers, {} orders, {} tickets, {} tools, {} eval cases, {} KB documents",
                customers.count(), orders.count(), tickets.count(), tools.count(), evalCases.count(),
                knowledge.list().size());
    }

    private void loadEvalCases(Path file) {
        for (String line : readLines(file)) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode n = Json.tree(line);
            EvalCase c = new EvalCase();
            c.setCaseId(n.path("case_id").asString());
            c.setTicketId(n.path("ticket_id").asString());
            c.setInput(n.path("input").asString(""));
            c.setExpected(n.path("expected"));
            evalCases.save(c);
        }
    }

    private void loadKnowledgeBase(Path dir) {
        List<KnowledgeService.IngestRequest> docs = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".md")).sorted().toList()) {
                String rel = "data/knowledge_base/" + f.getFileName();
                docs.add(KnowledgeService.parseMarkdown(Files.readString(f), rel));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read knowledge base at " + dir, e);
        }
        knowledge.ingest(docs);
    }

    /** A run cannot survive a restart; mark leftovers so new runs are not blocked. */
    private void failInterruptedEvalRuns() {
        evalRuns.findAll().stream().filter(r -> EvalRun.RUNNING.equals(r.getStatus())).forEach(r -> {
            r.setStatus(EvalRun.FAILED);
            r.setError("Interrupted by application restart");
            r.setCompletedAt(OffsetDateTime.now());
            evalRuns.save(r);
        });
    }

    private static <T> List<T> readArray(Path file, Class<T[]> type) {
        try {
            return List.of(Json.read(Files.readString(file), type));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read seed file " + file, e);
        }
    }

    private static List<String> readLines(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read seed file " + file, e);
        }
    }
}
