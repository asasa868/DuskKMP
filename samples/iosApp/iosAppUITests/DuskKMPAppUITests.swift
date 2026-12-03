import XCTest

final class DuskKMPAppUITests: XCTestCase {
    func testFailureRetryAndCancellation() {
        let app = XCUIApplication()
        app.launch()

        XCTAssertTrue(app.staticTexts["当前状态：初始"].waitForExistence(timeout: 10))
        app.buttons["模拟失败"].tap()
        XCTAssertTrue(app.staticTexts["当前状态：加载中"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["演示请求失败，请重试"].waitForExistence(timeout: 8))

        app.buttons["重试"].tap()
        XCTAssertTrue(app.staticTexts["林远"].waitForExistence(timeout: 8))
        app.buttons["取消"].tap()
        XCTAssertTrue(app.staticTexts["当前状态：已取消"].waitForExistence(timeout: 3))
    }
}
