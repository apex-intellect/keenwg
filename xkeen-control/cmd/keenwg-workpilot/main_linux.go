// Standalone single-name test helper for an OpenConnect --script-tun child.
package main

import (
	"fmt"
	"os"

	"github.com/apex-intellect/keenwg/xkeen-control/internal/workvpn"
)

func main() {
	if len(os.Args) == 5 && os.Args[1] == "run" {
		if err := run(os.Args[2], os.Args[3], os.Args[4]); err != nil {
			fmt.Fprintln(os.Stderr, "Pilot unavailable")
			os.Exit(1)
		}
		return
	}
	if len(os.Args) != 5 || (os.Args[1] != "offline" && os.Args[1] != "tunnel") {
		fmt.Fprintln(os.Stderr, "usage: keenwg-workpilot offline|tunnel host domain gateway-host")
		os.Exit(2)
	}
	if err := workvpn.Pilot(os.Args[2], os.Args[3], os.Args[4], os.Args[1] == "offline"); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}
