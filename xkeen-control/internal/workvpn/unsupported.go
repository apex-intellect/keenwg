//go:build !linux

package workvpn

import "errors"

func Bridge(string) error                      { return errors.New("OpenConnect bridge needs Linux") }
func (*Manager) start(Profile, Request) string { return "unsupported" }
