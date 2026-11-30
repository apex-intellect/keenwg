package routerlocal

import (
	"context"
	"errors"
	"sync"
	"time"
)

var (
	ErrRouterBusy        = errors.New("router control busy")
	ErrRouterCoolingDown = errors.New("router control temporarily unavailable")
)

// GuardedRunner limits this Companion process to one NDM command at a time.
// It never retries a command: a timed-out mutation may already have applied.
type GuardedRunner struct {
	next        Runner
	gate        chan struct{}
	slots       chan struct{}
	mu          sync.Mutex
	now         func() time.Time
	failures    int
	retryAt     time.Time
	lastSuccess time.Time
	events      []CommandEvent
	// Report receives only sanitized failures and the first subsequent success.
	Report func(CommandEvent)
}

// CommandEvent intentionally contains neither command arguments nor output.
type CommandEvent struct {
	At         int64  `json:"at"`
	Kind       string `json:"kind"`
	DurationMS int64  `json:"duration_ms"`
	Result     string `json:"result"`
}

type ControlHealth struct {
	SchemaVersion int            `json:"schema_version"`
	Status        string         `json:"status"`
	LastSuccessAt int64          `json:"last_success_at"`
	RetryAt       int64          `json:"retry_at"`
	Events        []CommandEvent `json:"events"`
}

func NewGuardedRunner(next Runner) *GuardedRunner {
	return &GuardedRunner{next: next, gate: make(chan struct{}, 1), slots: make(chan struct{}, 4), now: time.Now}
}

func (g *GuardedRunner) Run(ctx context.Context, command Command) ([]byte, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	// Allow a short, bounded queue so an ordinary background read does not
	// immediately interrupt a multi-command mutation. Never queue indefinitely.
	select {
	case g.slots <- struct{}{}:
		defer func() { <-g.slots }()
	default:
		return nil, ErrRouterBusy
	}
	wait := time.NewTimer(time.Second)
	defer wait.Stop()
	select {
	case g.gate <- struct{}{}:
		defer func() { <-g.gate }()
	case <-ctx.Done():
		return nil, ctx.Err()
	case <-wait.C:
		return nil, ErrRouterBusy
	}
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	g.mu.Lock()
	blocked := g.now().Before(g.retryAt)
	g.mu.Unlock()
	if blocked {
		return nil, ErrRouterCoolingDown
	}
	started := g.now()
	output, err := g.next.Run(ctx, command)
	g.mu.Lock()
	result := "ok"
	wasUnavailable := g.failures > 0
	if err == nil {
		g.failures = 0
		g.retryAt = time.Time{}
		g.lastSuccess = g.now()
	} else if ctx.Err() != nil || errors.Is(err, context.Canceled) {
		result = "cancelled"
	} else {
		result = "failed"
		if errors.Is(err, ErrCommandTimeout) {
			result = "timeout"
		}
		g.failures++
		if g.failures >= 2 {
			g.retryAt = g.now().Add(30 * time.Second)
		}
	}
	event := CommandEvent{At: started.Unix(), Kind: commandKind(command), DurationMS: g.now().Sub(started).Milliseconds(), Result: result}
	g.events = append(g.events, event)
	if len(g.events) > 64 {
		g.events = append([]CommandEvent(nil), g.events[len(g.events)-64:]...)
	}
	g.mu.Unlock()
	if g.Report != nil && (result == "failed" || result == "timeout" || (result == "ok" && wasUnavailable)) {
		g.Report(event)
	}
	return output, err
}

// Health is passive: dashboard polling must not generate more NDM commands.
// An expired cooldown is not evidence of recovery; only a real success is.
func (g *GuardedRunner) Health() ControlHealth {
	g.mu.Lock()
	defer g.mu.Unlock()
	status := "unknown"
	if g.failures > 0 {
		status = "unavailable"
	} else if !g.lastSuccess.IsZero() {
		status = "ok"
		if g.now().Sub(g.lastSuccess) > time.Minute {
			status = "stale"
		}
	}
	var success, retry int64
	if !g.lastSuccess.IsZero() {
		success = g.lastSuccess.Unix()
	}
	if g.now().Before(g.retryAt) {
		retry = g.retryAt.Unix()
	}
	return ControlHealth{1, status, success, retry, append([]CommandEvent{}, g.events...)}
}

func commandKind(c Command) string {
	switch c.value {
	case "show running-config":
		return "configuration_read"
	case "show interface":
		return "interfaces_read"
	case "show ip hotspot":
		return "devices_read"
	case "show ip dhcp bindings":
		return "leases_read"
	case "system configuration save":
		return "configuration_save"
	}
	if len(c.value) >= 15 && c.value[:15] == "show interface " {
		return "interface_read"
	}
	return "mutation"
}
