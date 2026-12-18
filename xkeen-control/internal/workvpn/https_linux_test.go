package workvpn

import (
	"bytes"
	"crypto/tls"
	"io"
	"net"
	"os"
	"strings"
	"testing"
	"time"
)

// Generate a ClientHello without reaching the real hostname.
func clientHello(t *testing.T, name string) []byte {
	t.Helper()
	a, b := net.Pipe()
	defer b.Close()
	go func() {
		defer a.Close()
		_ = a.SetDeadline(time.Now().Add(2 * time.Second))
		_ = tls.Client(a, &tls.Config{ServerName: name}).Handshake()
	}()
	var record [5]byte
	if _, e := io.ReadFull(b, record[:]); e != nil {
		t.Fatal(e)
	}
	data := make([]byte, int(record[3])*256+int(record[4]))
	if _, e := io.ReadFull(b, data); e != nil {
		t.Fatal(e)
	}
	return append(record[:], data...)
}

func TestPilotHTTPS(t *testing.T) {
	host := os.Getenv("KEENWG_OFFLINE_PILOT_HOST")
	remote := host != ""
	if !remote {
		host = "git.example.org"
	}
	for _, tc := range []struct {
		name  string
		allow bool
	}{
		{host, true}, {"personal.test", false}, {"192.0.2.1", false}, {host + ".invalid", false}, {"other." + host, false}, {"plain", false}, {"bad" + host, false}, {strings.ToUpper(host), true},
	} {
		payload := []byte("GET / HTTP/1.1\r\n\r\n")
		if tc.name != "plain" {
			payload = clientHello(t, tc.name)
		}
		if remote {
			c, e := net.DialTimeout("tcp4", "127.0.0.1:30443", time.Second)
			if e != nil {
				t.Fatal(e)
			}
			_ = c.SetDeadline(time.Now().Add(6 * time.Second))
			if _, e := c.Write(payload); e != nil {
				t.Fatal(e)
			}
			response, err := io.ReadAll(c)
			c.Close()
			expect := "BLOCK"
			if tc.allow {
				expect = "MATCH"
			}
			if err != nil || string(response) != expect {
				t.Fatalf("expected %s, got %q (%v)", expect, response, err)
			}
			t.Logf("%s: %s", tc.name, response)
			continue
		}
		a, b := net.Pipe()
		go func() { defer a.Close(); _, _ = a.Write(payload) }()
		captured := checkedHello(b, host)
		b.Close()
		if tc.allow && !bytes.Equal(captured, payload) || !tc.allow && len(captured) != 0 {
			t.Errorf("unexpected gate for %s", tc.name)
		}
	}
}
