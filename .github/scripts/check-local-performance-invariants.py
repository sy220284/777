#!/usr/bin/env python3
"""Guard Architecture 3.0 execution and performance invariants.

This guard checks hot-path anti-patterns and durable execution properties. It intentionally avoids
UI styling, prompt wording, file-size budgets, constructor/method counts, and exact implementation
shape. Product behavior belongs to tests; architecture ownership belongs to the structure guard.
"""

from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
LOCAL_ROOT = ROOT / "app/src/main/java/com/labteto/dshmobile/local"

EVENT_LOG = ROOT / "harness-core/src/main/kotlin/com/labteto/dshmobile/harness/session/SessionEventLog.kt"
REPOSITORY = ROOT / "app/src/main/java/com/labteto/dshmobile/local/session/LocalSessionRepository.kt"
DEEPSEEK = ROOT / "app/src/main/java/com/labteto/dshmobile/local/DeepSeekClient.kt"
CONTEXT_BUDGET = ROOT / "app/src/main/java/com/labteto/dshmobile/local/LocalContextBudget.kt"
SESSION_COORDINATOR = ROOT / "app/src/main/java/com/labteto/dshmobile/local/session/LocalSessionCoordinator.kt"
SESSION_STORAGE = ROOT / "app/src/main/java/com/labteto/dshmobile/local/runtime/LocalSessionStorageRuntime.kt"
SESSION_SNAPSHOT_PROVIDER = ROOT / "app/src/main/java/com/labteto/dshmobile/local/LocalCurrentSessionSnapshotComposition.kt"
SESSION_SNAPSHOT_BOUNDARY = ROOT / "app/src/main/java/com/labteto/dshmobile/local/session/LocalCurrentSessionSnapshotProvider.kt"
TRANSCRIPT_RUNTIME = ROOT / "app/src/main/java/com/labteto/dshmobile/local/session/LocalTranscriptRuntime.kt"
WORK_RUN_BINDING = ROOT / "app/src/main/java/com/labteto/dshmobile/local/work/LocalWorkRunBinding.kt"
MODEL_HISTORY_BUFFER = ROOT / "app/src/main/java/com/labteto/dshmobile/local/model/LocalModelHistoryBuffer.kt"
RUNTIME_DEFAULTS = ROOT / "app/src/main/java/com/labteto/dshmobile/local/runtime/LocalHarnessDefaults.kt"
TRANSCRIPT_HISTORY_LOADER = ROOT / "app/src/main/java/com/labteto/dshmobile/local/presentation/LocalTranscriptHistoryLoader.kt"
MODEL_REQUEST_COORDINATOR = ROOT / "app/src/main/java/com/labteto/dshmobile/local/LocalModelRequestCoordinator.kt"
MODEL_REQUEST_CONFIGURATION = ROOT / "app/src/main/java/com/labteto/dshmobile/local/model/LocalModelRequestConfiguration.kt"
RUNTIME_STATE_STORE = ROOT / "app/src/main/java/com/labteto/dshmobile/local/runtime/LocalRuntimeStateStore.kt"
TOOL_EXECUTION_COORDINATOR = ROOT / "app/src/main/java/com/labteto/dshmobile/local/LocalToolExecutionCoordinator.kt"
AGENT_RUN_COORDINATOR = ROOT / "app/src/main/java/com/labteto/dshmobile/local/runtime/LocalAgentRunCoordinator.kt"
SESSION_RUNTIME_REGISTRY = ROOT / "app/src/main/java/com/labteto/dshmobile/local/runtime/LocalSessionRuntimeRegistry.kt"
AUTOMATION_RUNTIME = ROOT / "app/src/main/java/com/labteto/dshmobile/local/automation/LocalAutomationRuntime.kt"
WORK_AUTOMATION_PORT = ROOT / "app/src/main/java/com/labteto/dshmobile/local/work/LocalWorkAutomationExecutionPort.kt"
AUTOMATION_WORKER = ROOT / "app/src/main/java/com/labteto/dshmobile/automation/HarnessAutomationWorker.kt"
EXECUTION_STATUS = ROOT / "app/src/main/java/com/labteto/dshmobile/local/runtime/LocalExecutionStatus.kt"

violations: list[str] = []


def read(path: Path) -> str:
    if not path.exists():
        violations.append(f"required execution-invariant source is missing: {path.relative_to(ROOT)}")
        return ""
    return path.read_text(encoding="utf-8")


def strip_comments(source: str) -> str:
    source = re.sub(r"/\*[\s\S]*?\*/", "", source)
    return re.sub(r"//.*$", "", source, flags=re.MULTILINE)


def kotlin_sources_under(relative_dir: str) -> dict[str, str]:
    base = ROOT / relative_dir
    if not base.exists():
        return {}
    return {
        path.relative_to(ROOT).as_posix(): strip_comments(path.read_text(encoding="utf-8"))
        for path in base.rglob("*.kt")
    }


def merge_sources(*groups: dict[str, str]) -> dict[str, str]:
    merged: dict[str, str] = {}
    for group in groups:
        merged.update(group)
    return merged


def contains_any(sources: dict[str, str], token: str) -> bool:
    return any(token in source for source in sources.values())


def paths_containing(sources: dict[str, str], token: str) -> list[str]:
    return sorted(path for path, source in sources.items() if token in source)


def kotlin_function_body(source: str, name: str) -> str | None:
    """Get one Kotlin function body with balanced delimiters, ignoring literals.

    This checks ownership within an executable function, so comments, strings,
    other functions and local variable renaming cannot satisfy or break a rule.
    """
    masked = list(source)
    ignored = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'')
    for match in ignored.finditer(source):
        for i in range(match.start(), match.end()):
            if masked[i] != "\n":
                masked[i] = " "
    code = "".join(masked)
    match = re.search(r"\bfun\s+" + re.escape(name) + r"\s*\(", code)
    if match is None:
        return None
    start = code.find("(", match.start())
    depth = 0
    end_params = -1
    for i in range(start, len(code)):
        if code[i] == "(":
            depth += 1
        elif code[i] == ")":
            depth -= 1
            if depth == 0:
                end_params = i
                break
    if end_params < 0:
        return None
    brace = code.find("{", end_params + 1)
    if brace < 0:
        return None
    depth = 0
    for i in range(brace, len(code)):
        if code[i] == "{":
            depth += 1
        elif code[i] == "}":
            depth -= 1
            if depth == 0:
                return code[brace + 1:i]
    return None


def snapshot_cursor_contract(source: str) -> bool:
    body = kotlin_function_body(source, "currentSnapshot")
    if body is None:
        return False
    boundary = re.search(
        r"\bval\s+(?P<id>[A-Za-z_]\w*)\s*=\s*localSessionSnapshotBoundary\s*\(",
        body,
    )
    if boundary is None:
        return False
    snapshot = re.search(
        r"\breturn\s+currentSnapshotProvider\s*\.\s*snapshot\s*\(",
        body[boundary.end():],
    )
    if snapshot is None:
        return False
    # The captured cursor must be supplied to the call in the same function.
    args = body[boundary.end() + snapshot.end():]
    return re.search(r"\bboundary\s*=\s*" + re.escape(boundary.group("id")) + r"\b", args) is not None


def frozen_model_route_contract(source: str, config_source: str = "") -> bool:
    body = kotlin_function_body(source, "complete")
    if body is None:
        return False
    profile = re.search(
        r"\bval\s+(?P<id>[A-Za-z_]\w*)\s*=\s*profile\s*\?:\s*modelGateway\s*\.\s*profileForRoute\s*\(",
        body,
    )
    if profile is None:
        frozen = re.search(
            r"\bval\s+(?P<id>[A-Za-z_]\w*)\s*=\s*(?P<name>freezeRequestConfiguration|freezeLocalModelRequestConfiguration)\s*\(",
            body,
        )
        if frozen is None:
            return False
        external = frozen.group("name") == "freezeLocalModelRequestConfiguration"
        if external:
            # The Model Capability accepts only caller-projected facts, never aggregate Feature state.
            if not re.search(r"\bselection\s*=\s*LocalModelRequestSelection\s*\(", body[frozen.end():]):
                return False
            if re.search(r"\bLocalHarnessState\b", config_source):
                return False
        helper = kotlin_function_body(config_source if external else source, frozen.group("name"))
        if helper is None:
            return False
        helper_profile = re.search(
            r"\bval\s+(?P<id>[A-Za-z_]\w*)\s*=\s*profile\s*\?:\s*modelGateway\s*\.\s*profileForRoute\s*\(",
            helper,
        )
        if helper_profile is None:
            return False
        helper_surface = re.search(
            r"\bval\s+(?P<id>[A-Za-z_]\w*)\s*=\s*" + re.escape(helper_profile.group("id"))
            + r"\s*\.\s*toRunModelSurface\s*\(\s*\)",
            helper[helper_profile.end():],
        )
        result_type = "FrozenLocalModelRequestConfiguration" if external else "FrozenRequestConfiguration"
        if helper_surface is None or not re.search(
            r"return\s+" + result_type + r"\s*\(\s*" + re.escape(helper_profile.group("id"))
            + r"\s*,\s*" + re.escape(helper_surface.group("id")) + r"\b",
            helper,
        ):
            return False
        surface = re.search(r"\bval\s+(?P<id>[A-Za-z_]\w*)\s*=\s*" + re.escape(frozen.group("id")) + r"\s*\.\s*surface\b", body[frozen.end():])
        if surface is None:
            return False
        rest = body[frozen.end() + surface.end():]
        recover = re.search(r"\bmodelStepRuntime\s*\.\s*recover\s*\(", rest)
        if recover is None:
            return False
        return re.search(r"\brequestRuntime\s*\.\s*complete\s*\(\s*surface\s*=\s*" + re.escape(surface.group("id")) + r"\b", rest[recover.end():]) is not None
    rest = body[profile.end():]
    surface = re.search(
        r"\bval\s+(?P<id>[A-Za-z_]\w*)\s*=\s*"
        + re.escape(profile.group("id")) + r"\s*\.\s*toRunModelSurface\s*\(\s*\)",
        rest,
    )
    if surface is None:
        return False
    rest = rest[surface.end():]
    recover = re.search(r"\bmodelStepRuntime\s*\.\s*recover\s*\(", rest)
    if recover is None:
        return False
    rest = rest[recover.end():]
    return re.search(
        r"\brequestRuntime\s*\.\s*complete\s*\(\s*surface\s*=\s*"
        + re.escape(surface.group("id")) + r"\b",
        rest,
    ) is not None




event_log = strip_comments(read(EVENT_LOG))
repository = strip_comments(read(REPOSITORY))
deepseek = strip_comments(read(DEEPSEEK))
context_budget = strip_comments(read(CONTEXT_BUDGET))
session_coordinator = strip_comments(read(SESSION_COORDINATOR))
session_storage = strip_comments(read(SESSION_STORAGE))
session_snapshot_provider = strip_comments(read(SESSION_SNAPSHOT_PROVIDER))
session_snapshot_boundary = strip_comments(read(SESSION_SNAPSHOT_BOUNDARY))
transcript_runtime = strip_comments(read(TRANSCRIPT_RUNTIME))
work_run_binding = strip_comments(read(WORK_RUN_BINDING))
model_history_buffer = strip_comments(read(MODEL_HISTORY_BUFFER))
runtime_defaults = strip_comments(read(RUNTIME_DEFAULTS))
transcript_history_loader = strip_comments(read(TRANSCRIPT_HISTORY_LOADER))
model_request_coordinator = strip_comments(read(MODEL_REQUEST_COORDINATOR))
model_request_configuration = strip_comments(read(MODEL_REQUEST_CONFIGURATION))
runtime_state_store = strip_comments(read(RUNTIME_STATE_STORE))
tool_execution_coordinator = strip_comments(read(TOOL_EXECUTION_COORDINATOR))
agent_run_coordinator = strip_comments(read(AGENT_RUN_COORDINATOR))
session_runtime_registry = strip_comments(read(SESSION_RUNTIME_REGISTRY))
automation_runtime = strip_comments(read(AUTOMATION_RUNTIME))
work_automation_port = strip_comments(read(WORK_AUTOMATION_PORT))
automation_worker = strip_comments(read(AUTOMATION_WORKER))
execution_status = strip_comments(read(EXECUTION_STATUS))

chat_sources = kotlin_sources_under("app/src/main/java/com/labteto/dshmobile/local/chat")
work_sources = kotlin_sources_under("app/src/main/java/com/labteto/dshmobile/local/work")
session_sources = kotlin_sources_under("app/src/main/java/com/labteto/dshmobile/local/session")
automation_sources = kotlin_sources_under("app/src/main/java/com/labteto/dshmobile/local/automation")
runtime_sources = kotlin_sources_under("app/src/main/java/com/labteto/dshmobile/local/runtime")
all_local_sources = kotlin_sources_under("app/src/main/java/com/labteto/dshmobile/local")

root_execution_sources = {}
for relative in (
    "app/src/main/java/com/labteto/dshmobile/local/LocalSessionLifecycleCoordinator.kt",
    "app/src/main/java/com/labteto/dshmobile/local/LocalToolExecutionCoordinator.kt",
):
    path = ROOT / relative
    if path.exists():
        root_execution_sources[relative] = strip_comments(path.read_text(encoding="utf-8"))

foreground_sources = merge_sources(chat_sources, work_sources, root_execution_sources)
recovery_sources = merge_sources(work_sources, session_sources, runtime_sources, root_execution_sources)

# Historical codecs may still parse old records, never inside live execution.
active_execution_sources = merge_sources(work_sources, root_execution_sources, automation_sources)
work_execution = strip_comments(read(ROOT / "app/src/main/java/com/labteto/dshmobile/local/work/LocalWorkAgentTurnExecutor.kt"))
model_runtime = strip_comments(read(ROOT / "app/src/main/java/com/labteto/dshmobile/local/model/LocalAgentModelRequestRuntime.kt"))

hot_sources = merge_sources(
    foreground_sources,
    session_sources,
    runtime_sources,
)


# ---- Bounded streaming and hot-state work ---------------------------------

def numeric_constant(name: str) -> int | None:
    match = re.search(rf"\bconst\s+val\s+{re.escape(name)}\s*=\s*([0-9_]+)(?:L)?", runtime_defaults)
    return int(match.group(1).replace("_", "")) if match else None


preview_chars = numeric_constant("MAX_STREAM_PREVIEW_CHARS")
if preview_chars is None or preview_chars > 8_192:
    violations.append(
        f"MAX_STREAM_PREVIEW_CHARS must remain bounded at <= 8192, got {preview_chars}"
    )

preview_interval = numeric_constant("STREAM_PREVIEW_INTERVAL_MS")
if preview_interval is None or not 16 <= preview_interval <= 250:
    violations.append(
        f"STREAM_PREVIEW_INTERVAL_MS must remain screen-friendly (16..250 ms), got {preview_interval}"
    )

for forbidden_hot_pattern in (
    "modelHistory.sumOf",
    "state.streamingAssistant + delta.content",
    "_state.update { it.copy(streamingAssistant",
    "state.messages.mapTo(hashSetOf()",
    "state.messages.maxOfOrNull(LocalHarnessMessage::createdAt)",
    'title = state.messages.firstOrNull { it.role == "user" }',
    "postTurnSnapshot.messages.lastOrNull",
):
    hits = paths_containing(hot_sources, forbidden_hot_pattern)
    if hits:
        violations.append(
            f"hot execution surface contains forbidden unbounded pattern {forbidden_hot_pattern!r}: " + ", ".join(hits)
        )

# Model-history accounting has one owner. No extracted execution surface may mutate the raw list.
for forbidden_mutation in (
    "modelHistory +=",
    "modelHistory.add(",
    "modelHistory.clear()",
):
    hits = paths_containing(hot_sources, forbidden_mutation)
    if hits:
        violations.append(
            f"execution surface bypassed LocalModelHistoryBuffer via {forbidden_mutation!r}: "
            + ", ".join(hits)
        )
if re.search(r"\bmodelHistory\s*\[[^\]]+\]\s*=", "\n".join(hot_sources.values())):
    violations.append("execution surface mutates raw modelHistory entries outside LocalModelHistoryBuffer")

for cached_metric in ("encodedChars", "estimatedTokens"):
    if re.search(rf"\bvar\s+{cached_metric}\s*:\s*Int", model_history_buffer) is None:
        violations.append("LocalModelHistoryBuffer lost cached metric: " + cached_metric)


# ---- Bounded durable history ----------------------------------------------

for required_event_api in ("pageBeforeChronological", "pageBeforeNewestFirst", "pageAfter", "latestMatching", "forEachAfter"):
    if re.search(rf"\bfun\s+{required_event_api}\s*\(", event_log) is None:
        violations.append("SessionEventLog lost bounded/recent history API: " + required_event_api)

if "val events = snapshot()" in event_log:
    violations.append("SessionEventLog.read must not materialize the complete event archive")
if "orderedFilesUnsafe().asReversed()" not in event_log:
    violations.append("SessionEventLog newest-first paths lost reverse segment traversal")
if "RandomAccessFile(source, \"r\")" not in event_log:
    violations.append("SessionEventLog restart/tail recovery lost bounded reverse file access")

for token in (
    "LOCAL_TRANSCRIPT_HISTORY_MAX_PAGES_PER_LOAD",
    "LOCAL_TRANSCRIPT_HISTORY_MAX_RAW_MESSAGES_PER_LOAD",
):
    if token not in transcript_history_loader:
        violations.append("foreground transcript loading lost total-call budget: " + token)

# Reject unbounded event calls, even with whitespace, aliases or bound references.
# The guard searches for calls rather than relying on an eventLog variable name.
FULL_HISTORY_CALL = re.compile(r"(?:\?\s*)?\.\s*events\s*\(\s*\)|::\s*events\b")


def has_full_history_scan(source: str) -> bool:
    return FULL_HISTORY_CALL.search(strip_comments(source)) is not None


for path, source in merge_sources(chat_sources, work_sources).items():
    if has_full_history_scan(source):
        violations.append(f"{path} scans the full Session event archive on a Feature hot path")


def check_full_history_reference(source_map: dict[str, str], relative: str) -> str | None:
    """A missing audit target fails closed instead of scanning an empty string."""
    source = source_map.get(relative)
    if source is None:
        return f"missing required full-history audit target: {relative}"
    if has_full_history_scan(source):
        return f"{relative} uses full-history events() for recent attribution"
    return None


for relative, owner_sources in (
    ("app/src/main/java/com/labteto/dshmobile/local/work/LocalSubagentRunner.kt", work_sources),
    ("app/src/main/java/com/labteto/dshmobile/local/TokenUsageAnalytics.kt", all_local_sources),
):
    violation = check_full_history_reference(owner_sources, relative)
    if violation:
        violations.append(violation)


if (
    "fun appendMessages(messages: List<LocalHarnessMessage>, runtimeWindowMessages: Int)" not in transcript_runtime
    or "state.appendMessages(messages, runtimeWindowMessages)" not in transcript_runtime
    or "(current.messages + messages).takeLast(runtimeWindowMessages)" not in work_run_binding
):
    violations.append(
        "Transcript projection must preserve a bounded visible window through its narrow state port"
    )

if (
    "summaryCache" not in repository
    or "LocalSessionSummaryIndex" not in repository
):
    violations.append("LocalSessionRepository lost lightweight summary caching/indexing")


# ---- Session persistence and recovery ordering ----------------------------

if (
    "messages = emptyList()" not in session_snapshot_provider
    or "transcriptWindow = state.messages.takeLast(runtimeWindowMessages)" not in session_snapshot_provider
):
    violations.append("Session snapshots must keep full transcript out of the snapshot payload")

if "controlProjectedThroughSequence = eventLog.latestSequence()" not in session_snapshot_boundary:
    violations.append("Session snapshot boundary lost durable control cursor capture")
if not snapshot_cursor_contract(session_storage):
    violations.append(
        "Session persistence must capture durable projection cursors before materializing mutable Feature state"
    )

session_inbox_contract_path = (
    "app/src/main/java/com/labteto/dshmobile/local/session/LocalSessionTranscriptProjection.kt"
)
session_inbox_contract = all_local_sources.get(session_inbox_contract_path, "")
if 'LOCAL_AGENT_INBOX_EVENT_TYPE = "agent/inbox/spliced"' not in session_inbox_contract:
    violations.append("Shared Session must own the canonical durable inbox event discriminator")
if 'LOCAL_QUEUED_USER_TIMELINE_ACTION = "queued-user-timeline"' not in session_inbox_contract:
    violations.append("Shared Session must own the durable queued-user transcript action discriminator")

for path, source in all_local_sources.items():
    if path != session_inbox_contract_path and '"agent/inbox/spliced"' in source:
        violations.append(
            f"{path} hard-codes the durable Agent inbox event type; use LOCAL_AGENT_INBOX_EVENT_TYPE"
        )
    if "eventLog.append(LOCAL_AGENT_INBOX_EVENT_TYPE" in source and "encodeLocalAgentInboxEvent(" not in source:
        violations.append(
            f"{path} writes Agent inbox state without encodeLocalAgentInboxEvent"
        )

# Recovery must reject stale ownership before late foreground Work commits.
if not contains_any(work_sources, "agentRunCoordinator.ensureCurrentOwner("):
    violations.append("Work execution lost the durable late-commit ownership fence")


# ---- Runtime ownership, route freeze, and tool execution ------------------

resource_scheduler_owners = paths_containing(all_local_sources, "HarnessResourceScheduler(")
expected_scheduler_owner = [
    "app/src/main/java/com/labteto/dshmobile/local/runtime/LocalRuntimeStateStore.kt"
]
if resource_scheduler_owners != expected_scheduler_owner:
    violations.append(
        "HarnessResourceScheduler must have exactly one Runtime owner; found: "
        + ", ".join(resource_scheduler_owners)
    )
for required_resource_contract in (
    "internal val resourceScheduler = HarnessResourceScheduler(",
    "internal suspend fun <T> withModelRequestResource(",
    "HarnessResourceKind.MODEL_REQUEST",
    "resourceScheduler.withResource(",
):
    if required_resource_contract not in runtime_state_store:
        violations.append(
            "LocalRuntimeStateStore lost shared resource ownership: " + required_resource_contract
        )
if "scheduler.withResource(HarnessResourceKind.MODEL_REQUEST" not in model_runtime:
    violations.append("Shared model execution must own the MODEL_REQUEST lease")

if not (0 <= automation_worker.find("preflightTask.isReadOnlyArchive")
        < automation_worker.find("task.isReadOnlyArchive")
        < automation_worker.find("runtime.prepareWorkSession(")
        < automation_worker.find("runtime.runWork(")):
    violations.append("Archived automation must be rejected before session preparation and execution")

for path, source in work_sources.items():
    if path.endswith(("LocalWorkAutomationSession.kt", "LocalWorkAutomationExecutionCoordinator.kt")):
        if ".isArchivedRecord()" not in source:
            violations.append(f"{path} must reject both CHAT and historical GROUP identities")

for expected in (
    "val action = binding.activeAction",
    "val runPolicy = action.policy",
    "val canExecute = runPolicy.allowToolExecution",
    "withTools = canExecute",
    "allowMutation = runPolicy.allowToolExecution",
    "if (canExecute) workModelHistoryRuntime.claimTaskSteering(binding, action)",
    "check(canExecute || reply.toolCalls.isEmpty())",
    "if (!canExecute) return@AgentToolExecutor ",
    "if (!canExecute) return@AgentToolBatchExecutor ",
):
    if expected not in work_execution:
        violations.append("Per-turn execution contract lost: " + expected)
for forbidden in ("allowMutation = true", "withTools = true", ".drainCommitted(", "localAgentRunPolicy("):
    if forbidden in work_execution:
        violations.append("Per-turn execution bypass: " + forbidden)

for terminal_status in ("DELIVERED", "SKIPPED", "BLOCKED", "CANCELLED", "FAILED"):
    if terminal_status not in execution_status:
        violations.append("shared execution status lost terminal state: " + terminal_status)

for port_name, source in (
    ("Work Automation execution Port", work_automation_port),
):
    if "val status:" not in source:
        violations.append(f"{port_name} must return a structured status instead of exception-only outcome")
    if "LocalExecutionStatus" not in source:
        violations.append(f"{port_name} must use the shared execution terminal status contract")

for terminal_status in ("DELIVERED", "SKIPPED", "BLOCKED", "CANCELLED", "FAILED"):
    if f"LocalAutomationRunStatus.{terminal_status}" not in automation_worker:
        violations.append(
            "Automation Worker lost explicit settlement for terminal status: " + terminal_status
        )

tracked_tool_execution_owners = paths_containing(all_local_sources, ".executeTracked(")
expected_tool_execution_owner = [
    "app/src/main/java/com/labteto/dshmobile/local/LocalToolExecutionCoordinator.kt"
]
if tracked_tool_execution_owners != expected_tool_execution_owner:
    violations.append(
        "tracked ToolRegistry execution must have one shared policy owner; found: "
        + ", ".join(tracked_tool_execution_owners)
    )
for required_tool_boundary in (
    "LocalToolPolicy.canonical(",
    "planModeEnabled",
    "allowMutation",
    "ToolContext(",
    "registry.executeTracked(",
):
    if required_tool_boundary not in tool_execution_coordinator:
        violations.append(
            "LocalToolExecutionCoordinator lost tool policy/side-effect boundary: "
            + required_tool_boundary
        )

if "modelGateway.profileForRoute(" not in model_request_coordinator + model_request_configuration:
    violations.append(
        "model request must resolve the route into a frozen profile before retries/recovery"
    )
# Exactly-once invocation is a behavioral contract covered by model-request tests;
# do not freeze the source-level number of calls across valid refactors.
if not frozen_model_route_contract(model_request_coordinator, model_request_configuration):
    violations.append(
        "model route/profile must freeze before request recovery and retry orchestration"
    )
# frozen_model_route_contract also verifies the actual provider invocation
# uses the previously bound, locally frozen run surface.

for required_agent_owner_fact in (
    "runOwners = AgentRunOwnership()",
    "runOwners.commit(context.ownership(), terminal = terminal)",
    "fun isCurrentOwner(context: LocalAgentRunContext)",
    "fun ensureCurrentOwner(context: LocalAgentRunContext)",
):
    if required_agent_owner_fact not in agent_run_coordinator:
        violations.append(
            "LocalAgentRunCoordinator lost run-identity ownership fact: " + required_agent_owner_fact
        )

for required_session_owner_api in (
    "typealias LocalSessionRuntimeLease = SessionExecutionLease",
    "suspend fun <T> withOwner(",
    "fun tryAcquire(",
    "suspend fun acquire(",
    "suspend fun acquireAll(",
):
    if required_session_owner_api not in session_runtime_registry:
        violations.append(
            "LocalSessionRuntimeRegistry lost process-wide session ownership API: "
            + required_session_owner_api
        )
shared_session_execution = (
    ROOT / "harness-core/src/main/kotlin/com/labteto/dshmobile/harness/session/SessionExecutionRegistry.kt"
).read_text()
if "executions.acquireAll(sessionIds, kind.owner())" not in session_runtime_registry:
    violations.append("Android session adapter must use the single Shared Session registry")

def stable_bulk_session_lease_order(source: str) -> bool:
    """Recognize a sorted bulk lease plan and reject silent ID filtering."""
    if "suspend fun acquireAll(" not in source or "\n    fun requireOwner(" not in source:
        return False
    bulk = source.split("suspend fun acquireAll(", 1)[1].split("\n    fun requireOwner(", 1)[0]
    # Validate the entire batch before reserving any session.
    if not re.search(r"require\s*\(\s*sessionIds\.none\s*\(\s*String::isBlank\s*\)\s*\)", bulk):
        return False
    planned = re.search(
        r"\bval\s+(\w+)\s*=\s*sessionIds\.distinct\s*\(\s*\)\s*\.sorted\s*\(\s*\)",
        bulk,
    )
    if planned:
        variable = re.escape(planned.group(1))
        return re.search(
            rf"\b{variable}\.forEach\s*\{{[^}}]*\bacquire\s*\(\s*it\s*,\s*owner\s*\)",
            bulk,
            re.S,
        ) is not None
    return re.search(
        r"sessionIds\.distinct\s*\(\s*\)\s*\.sorted\s*\(\s*\)\s*\.forEach\s*\{[^}]*\bacquire\s*\(\s*it\s*,\s*owner\s*\)",
        bulk,
        re.S,
    ) is not None


if not stable_bulk_session_lease_order(shared_session_execution):
    violations.append(
        "multi-session ownership must reject blank IDs and acquire leases in stable order"
    )


# ---- Protocol/runtime anti-bypass rules -----------------------------------

if "parse(synthetic.toString())" in deepseek:
    violations.append("DeepSeek streaming rebuilt a synthetic full response instead of incremental parsing")

if "usageMode: LocalUsageMode" in context_budget or "DEFAULT_CHAT_TOOL_RESULT_TOKENS" in context_budget:
    violations.append("context/tool-result budget forked by product mode instead of using one shared capability")

for forbidden_fallback in (
    '"to", "vision-tool"',
    '"multimodal/fallback"',
):
    hits = paths_containing(foreground_sources, forbidden_fallback)
    if hits:
        violations.append(
            "foreground execution must use the unified frozen-profile Vision route; "
            "parallel fallback found in: " + ", ".join(hits)
        )

# Compatibility Chat-context decoding stays outside active/proactive execution paths.
for path, source in active_execution_sources.items():
    if "withLegacyFallback" in source:
        violations.append(
            f"{path} uses compatibility Chat context fallback inside active execution"
        )

# Mutation-style regression checks: both historical bypasses must fail closed.
if "--self-test" in sys.argv:
    target = "app/src/main/java/com/labteto/dshmobile/local/work/LocalSubagentRunner.kt"
    assert check_full_history_reference({}, target) is not None
    for sample in (
        "eventLog().events()",
        "eventLog () . events ( )",
        "val log = eventLog(); log . events(\n )",
        "eventLog()?.events()",
        "val reader = eventLog()::events",
    ):
        assert check_full_history_reference({target: sample}, target) is not None, sample
    for safe in ("eventLog().latestMatching()", "val events = listOf(1)", "// log.events()"):
        assert check_full_history_reference({target: safe}, target) is None, safe
    # Structural positive and mutation negatives: harmless variable renames pass,
    # wrong dataflow or execution ordering fails even with the same tokens present.
    snapshot_ok = """internal fun currentSnapshot(id: String): Thing? {
        val cursor = localSessionSnapshotBoundary(log)
        return currentSnapshotProvider.snapshot(id, boundary = cursor)
    }"""
    assert snapshot_cursor_contract(snapshot_ok)
    assert not snapshot_cursor_contract(snapshot_ok.replace("boundary = cursor", "boundary = other"))
    assert not snapshot_cursor_contract(snapshot_ok.replace("return currentSnapshotProvider.snapshot(id, boundary = cursor)", "return other.snapshot(id, boundary = cursor)"))
    model_ok = """suspend fun complete(profile: Profile?): Reply {
        val selected = profile ?: modelGateway.profileForRoute(id)
        val fixed = selected.toRunModelSurface()
        return modelStepRuntime.recover(initialMessages = listOf()) {
            requestRuntime.complete(surface = fixed, messages = emptyList())
        }
    }"""
    assert frozen_model_route_contract(model_ok)
    assert not frozen_model_route_contract(model_ok.replace("surface = fixed", "surface = mutableSurface"))
    assert not frozen_model_route_contract(model_ok.replace("selected.toRunModelSurface()", "profile.toRunModelSurface()"))
    assert not frozen_model_route_contract(model_ok.replace("modelStepRuntime.recover(", "other.recover("))
    model_stage_ok = """suspend fun complete(profile: Profile?): Reply {
        val frozen = freezeRequestConfiguration(snapshot, profile, tools, temperature)
        val fixed = frozen.surface
        return modelStepRuntime.recover(initialMessages = listOf()) {
            requestRuntime.complete(surface = fixed, messages = emptyList())
        }
    }
    private fun freezeRequestConfiguration(): FrozenRequestConfiguration {
        val selected = profile ?: modelGateway.profileForRoute(id)
        val surface = selected.toRunModelSurface()
        return FrozenRequestConfiguration(selected, surface, null)
    }"""
    assert frozen_model_route_contract(model_stage_ok)
    assert not frozen_model_route_contract(model_stage_ok.replace("val frozen = freezeRequestConfiguration", "val frozen = other"))
    assert not frozen_model_route_contract(model_stage_ok.replace("selected, surface, null", "selected, mutableSurface, null"))
    assert not frozen_model_route_contract(model_stage_ok.replace("val fixed = frozen.surface", "val fixed = other.surface"))
    assert not frozen_model_route_contract(model_stage_ok.replace("surface = fixed", "surface = mutableSurface"))
    model_external_ok = """suspend fun complete(profile: Profile?): Reply {
        val frozen = freezeLocalModelRequestConfiguration(
            selection = LocalModelRequestSelection(sessionId, id, model, baseUrl),
            profile = profile,
        )
        val fixed = frozen.surface
        return modelStepRuntime.recover(initialMessages = listOf()) {
            requestRuntime.complete(surface = fixed, messages = emptyList())
        }
    }"""
    model_external_helper = """internal suspend fun freezeLocalModelRequestConfiguration(
        selection: LocalModelRequestSelection,
        profile: Profile?,
    ): FrozenLocalModelRequestConfiguration {
        val selected = profile ?: modelGateway.profileForRoute(selection.activeProfileId, selection.model, selection.baseUrl)
        val surface = selected.toRunModelSurface()
        return FrozenLocalModelRequestConfiguration(selected, surface, null)
    }"""
    assert frozen_model_route_contract(model_external_ok, model_external_helper)
    assert not frozen_model_route_contract(model_external_ok.replace("selection = LocalModelRequestSelection", "selection = other"), model_external_helper)
    assert not frozen_model_route_contract(model_external_ok, model_external_helper.replace("selected, surface, null", "selected, mutableSurface, null"))
    assert not frozen_model_route_contract(model_external_ok, model_external_helper.replace("selected.toRunModelSurface()", "profile.toRunModelSurface()"))
    assert not frozen_model_route_contract(model_external_ok.replace("surface = fixed", "surface = mutableSurface"), model_external_helper)
    assert not frozen_model_route_contract(model_external_ok, model_external_helper + "\\nclass Bad { val state: LocalHarnessState? = null }")
    # A stable named plan is valid; removing sorting, validation or the exact lease is not.
    assert stable_bulk_session_lease_order(shared_session_execution)
    assert not stable_bulk_session_lease_order(
        shared_session_execution.replace("sessionIds.distinct().sorted()", "sessionIds.distinct()")
    )
    assert not stable_bulk_session_lease_order(
        shared_session_execution.replace("sessionIds.none(String::isBlank)", "sessionIds.any(String::isBlank)")
    )
    assert not stable_bulk_session_lease_order(
        shared_session_execution.replace("leases += acquire(it, owner)", "leases += acquire(other, owner)")
    )
    print("[architecture-3] execution guard self-test passed")
    sys.exit(0)

if violations:
    print("Architecture 3.0 execution invariant guard failed:", file=sys.stderr)
    for violation in violations:
        print(f"  - {violation}", file=sys.stderr)
    sys.exit(1)

print("[architecture-3] OK: execution/performance invariants hold")
