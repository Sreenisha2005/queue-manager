package app.queue.support;

import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

/** Puts the {@link TestClock} back to its default before every test method. */
class TestClockReset extends AbstractTestExecutionListener {

	@Override
	public void beforeTestMethod(TestContext testContext) {
		testContext.getApplicationContext().getBean(TestClock.class).reset();
	}
}
