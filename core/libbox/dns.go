package libbox

import (
	"context"
	"errors"
	"strings"
	"sync"

	box "github.com/sagernet/sing-box/experimental/libbox"
)

// LocalDNSTransport resolves with Android's own resolver, on the real
// network. The app answers through the context it is handed and returns when
// the answer is in (or the question was called off).
type LocalDNSTransport interface {
	Raw() bool
	Lookup(ctx *ExchangeContext, network string, domain string) error
	Exchange(ctx *ExchangeContext, message []byte) error
}

// Func is a callback of the app's.
type Func interface {
	Invoke() error
}

// ExchangeContext takes the answer to one question.
type ExchangeContext struct {
	context context.Context
	done    chan struct{}

	mu        sync.Mutex
	answered  bool
	raw       []byte
	addresses []string
	rcode     int32
	errno     int32
}

// OnCancel calls back when the core gives the question up; not after the
// answer is in.
func (c *ExchangeContext) OnCancel(callback Func) {
	if callback == nil {
		return
	}
	go func() {
		select {
		case <-c.context.Done():
			select {
			case <-c.done:
				// answered first: both were ready, and the answer counts
				return
			default:
			}
			callback.Invoke()
		case <-c.done:
		}
	}()
}

// Success takes the addresses of a lookup, one a line.
func (c *ExchangeContext) Success(result string) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.answered = true
	c.addresses = c.addresses[:0]
	for _, line := range strings.Split(result, "\n") {
		if line = strings.TrimSpace(line); line != "" {
			c.addresses = append(c.addresses, line)
		}
	}
}

// RawSuccess takes the answer to a raw question as it came.
func (c *ExchangeContext) RawSuccess(result []byte) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.answered = true
	c.raw = append([]byte(nil), result...)
}

// ErrorCode takes a DNS answer code other than success.
func (c *ExchangeContext) ErrorCode(code int32) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.answered = true
	c.rcode = code
}

// ErrnoCode takes a system error number.
func (c *ExchangeContext) ErrnoCode(code int32) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.answered = true
	c.errno = code
}

// dnsTransport asks the app and hands the core what the app answered.
type dnsTransport struct{ app LocalDNSTransport }

func (t *dnsTransport) Raw() bool { return t.app != nil && t.app.Raw() }

// ask runs one question of the app's kind; the answer is in the context it returns.
func (t *dnsTransport) ask(ctx context.Context, run func(c *ExchangeContext) error) (*ExchangeContext, error) {
	if t.app == nil {
		return nil, errors.New("no local DNS transport")
	}
	c := &ExchangeContext{context: ctx, done: make(chan struct{})}
	err := run(c)
	close(c.done)
	if err != nil {
		return nil, err
	}
	c.mu.Lock()
	answered := c.answered
	c.mu.Unlock()
	if !answered {
		// called off before an answer came
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		return nil, errors.New("local DNS: no answer")
	}
	return c, nil
}

func (t *dnsTransport) Lookup(ctx context.Context, network string, domain string) (box.LocalDNSLookupResult, error) {
	c, err := t.ask(ctx, func(c *ExchangeContext) error { return t.app.Lookup(c, network, domain) })
	if err != nil {
		return box.LocalDNSLookupResult{}, err
	}
	return box.LocalDNSLookupResult{Addresses: c.addresses, Rcode: c.rcode, Errno: c.errno}, nil
}

func (t *dnsTransport) Exchange(ctx context.Context, message []byte) (box.LocalDNSExchangeResult, error) {
	c, err := t.ask(ctx, func(c *ExchangeContext) error { return t.app.Exchange(c, message) })
	if err != nil {
		return box.LocalDNSExchangeResult{}, err
	}
	return box.LocalDNSExchangeResult{Message: c.raw, Rcode: c.rcode, Errno: c.errno}, nil
}

var _ box.LocalDNSTransport = (*dnsTransport)(nil)
