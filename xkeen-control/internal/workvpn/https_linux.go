package workvpn

import (
	"bytes"
	"crypto/tls"
	"errors"
	"io"
	"net"
	"slices"
	"strings"
	"time"
)

// Read just the ClientHello using Go's TLS parser. Never send a server
// response or terminate TLS. Replay the exact bytes only after a match.
type helloReader struct {
	net.Conn
	src io.Reader
}

func (c helloReader) Read(b []byte) (int, error) { return c.src.Read(b) }
func (c helloReader) Write([]byte) (int, error)  { return 0, io.ErrClosedPipe }

func checkedHello(c net.Conn, host string) []byte {
	prefix, ech := inspectHello(c, host)
	if ech {
		return nil
	}
	return prefix
}

func inspectHello(c net.Conn, host string) ([]byte, bool) {
	if !validDNS(host) || c.SetReadDeadline(time.Now().Add(5*time.Second)) != nil {
		return nil, false
	}
	var buf bytes.Buffer
	view := helloReader{c, io.TeeReader(io.LimitReader(c, 32768), &buf)}
	match := false
	ech := false
	parser := tls.Server(view, &tls.Config{GetConfigForClient: func(info *tls.ClientHelloInfo) (*tls.Config, error) {
		// A browser may send a GREASE extension. It cannot be distinguished
		// from genuine ECH here. Never infer the inner name from this flag.
		ech = slices.Contains(info.Extensions, uint16(0xfe0d))
		match = strings.EqualFold(info.ServerName, host)
		return nil, errors.New("inspection complete")
	}})
	_ = parser.Handshake()
	if !match {
		return nil, false
	}
	return buf.Bytes(), ech
}
