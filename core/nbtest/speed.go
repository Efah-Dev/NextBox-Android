package nbtest

import nbcore "nextbox/mobile"

// SpeedTest measures the download speed of the given nodes (comma separated
// ids) one after another, through an in-process core (nbcore.SpeedTest does
// the measuring, shared with NextBox for Windows). It blocks until done or
// stopped and says whether it ran to its end; results are saved on the
// nodes. token and background: see nbcore.BeginTest.
func SpeedTest(ids string, token int64, background bool, h nbcore.SpeedHandler) (bool, error) {
	return nbcore.SpeedTest(ids, token, background, &coreProxy{}, h)
}

// coreProxy is the temporary core of a speed test (nbcore.TestProxy).
type coreProxy struct{ stop func() }

func (p *coreProxy) Start(ids string, port int32, secret string) error {
	stop, err := startTestCore(ids, port, secret)
	if err != nil {
		return err
	}
	p.stop = stop
	return nil
}

func (p *coreProxy) Stop() {
	if p.stop != nil {
		p.stop()
		p.stop = nil
	}
}

// UnlockCheck checks the streaming and AI services through the given nodes
// (comma separated ids) with an in-process core (nbcore.UnlockCheck). It
// blocks until done or nbcore.CancelTest; results are saved on the nodes.
// token: see nbcore.BeginTest.
func UnlockCheck(ids string, token int64, h nbcore.UnlockHandler) error {
	return nbcore.UnlockCheck(ids, token, &coreProxy{}, h)
}
