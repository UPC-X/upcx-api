Feature: Coordinating the meeting
  Buyer and seller agree in the conversation on where and when they will meet on campus.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Ana published a listing delivered at the "San Miguel" campus
    And Bruno contacted Ana about the listing

  @US33
  Scenario: The meeting point is agreed on campus
    When Bruno proposes to meet at a suggested point of the "San Miguel" campus
    Then the conversation records that point as the official delivery place

  @US33
  Scenario: A meeting point at another campus is flagged
    When Bruno proposes to meet at the "Villa" campus
    Then the proposal is refused because the meeting must be at the listing's campus
    And the conversation still has no deal

  @US34
  Scenario: The agreed date and time are recorded
    Given Bruno proposed to meet tomorrow at 14:30
    When Ana accepts the proposal
    Then the deal records the agreed date and time
    And the listing is reserved for the deal

  @US34
  Scenario: Changing an accepted proposal asks the counterpart to accept again
    Given Bruno and Ana accepted a meeting
    When Ana moves the meeting to another time
    Then the previous acceptance is invalidated
    And Bruno is asked to accept the new proposal
