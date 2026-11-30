package routerlocal

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"testing"
	"time"
)

type runnerFunc func(context.Context, Command) ([]byte, error)

func (f runnerFunc) Run(ctx context.Context, c Command) ([]byte, error) { return f(ctx, c) }

func TestGuardBoundsConcurrentWaitWithoutExecutingInParallel(t *testing.T) {
	started, release, done := make(chan struct{}), make(chan struct{}), make(chan struct{})
	g := NewGuardedRunner(runnerFunc(func(context.Context, Command) ([]byte, error) {
		close(started)
		<-release
		return nil, nil
	}))
	go func() { defer close(done); _, _ = g.Run(context.Background(), QueryRunningConfig()) }()
	<-started
	if _, err := g.Run(context.Background(), QueryInterfaces()); !errors.Is(err, ErrRouterBusy) {
		t.Errorf("got %v", err)
	}
	close(release)
	<-done
}

func TestGuardWaitingRequestRespectsCancellation(t *testing.T) {
	started, release, done := make(chan struct{}), make(chan struct{}), make(chan struct{})
	g := NewGuardedRunner(runnerFunc(func(context.Context, Command) ([]byte, error) { close(started); <-release; return nil, nil }))
	go func() { defer close(done); _, _ = g.Run(context.Background(), QueryInterfaces()) }()
	<-started
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Millisecond)
	defer cancel()
	_, err := g.Run(ctx, QueryInterfaces())
	if !errors.Is(err, context.DeadlineExceeded) {
		t.Errorf("wait error=%v", err)
	}
	close(release)
	<-done
	if g.Health().Status != "ok" {
		t.Fatal("waiting cancellation affected router status")
	}
}

func TestGuardCooldownRecoveryAndSanitizedBoundedHistory(t *testing.T) {
	now := time.Unix(100, 0)
	calls := 0
	var reported []CommandEvent
	g := NewGuardedRunner(runnerFunc(func(context.Context, Command) ([]byte, error) {
		calls++
		if calls <= 2 {
			return nil, ErrCommandTimeout
		}
		return []byte("private-response"), nil
	}))
	g.now = func() time.Time { return now }
	g.Report = func(e CommandEvent) { reported = append(reported, e) }
	command := Command{value: "interface Wireguard0 wireguard peer secret-key connect"}
	if g.Health().Status != "unknown" {
		t.Fatal("new runner must be unknown")
	}
	for i := 0; i < 2; i++ {
		_, _ = g.Run(context.Background(), command)
	}
	if _, err := g.Run(context.Background(), command); !errors.Is(err, ErrRouterCoolingDown) {
		t.Fatal(err)
	}
	if calls != 2 || g.Health().RetryAt != 130 {
		t.Fatal("commands were retried during cooldown")
	}
	now = now.Add(31 * time.Second)
	if g.Health().Status != "unavailable" {
		t.Fatal("time alone cannot prove recovery")
	}
	if _, err := g.Run(context.Background(), command); err != nil {
		t.Fatal(err)
	}
	if g.Health().Status != "ok" || len(reported) != 3 {
		t.Fatal("recovery missing")
	}
	for i := 0; i < 70; i++ {
		_, _ = g.Run(context.Background(), command)
	}
	health := g.Health()
	if len(health.Events) != 64 || calls != 73 {
		t.Fatal("history not bounded or health performs commands")
	}
	data, _ := json.Marshal(health)
	if strings.Contains(string(data), "secret") || strings.Contains(string(data), "private-response") {
		t.Fatal("sensitive data in diagnostics")
	}
	now = now.Add(61 * time.Second)
	if g.Health().Status != "stale" {
		t.Fatal("old success shown as fresh")
	}
}

func TestGuardCancellationDoesNotTripCircuit(t *testing.T) {
	g := NewGuardedRunner(runnerFunc(func(context.Context, Command) ([]byte, error) { return nil, context.Canceled }))
	for i := 0; i < 3; i++ {
		_, _ = g.Run(context.Background(), QueryInterfaces())
	}
	if g.Health().Status != "unknown" || g.Health().RetryAt != 0 {
		t.Fatal("cancellation marked router unavailable")
	}
}
