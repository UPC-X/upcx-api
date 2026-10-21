@US35
Feature: Cancelling the agreed meeting
  Either student calls off the meeting while the delivery is pending and tells the other why. The conversation stays
  open, so both can coordinate again, up to three meetings that fall through.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Ana published a listing delivered at the "Monterrico" campus
    And Bruno contacted Ana about the listing
    And Bruno and Ana accepted a meeting

  Scenario: The meeting is cancelled before it happens
    When Ana cancels the meeting because "Me cruzo con un examen"
    Then the deal is "cancelled"
    And the conversation shows that Ana cancelled because "Me cruzo con un examen"
    And the listing is available again

  Scenario: A completed delivery cannot be cancelled
    Given both students confirmed the delivery
    When Bruno cancels the meeting
    Then the cancellation is refused because the delivery was already completed
    And the deal is "completed"

  Scenario: The students coordinate again after a cancellation
    Given Ana cancelled the meeting
    When Bruno proposes a new meeting
    Then the conversation has a new proposal waiting for Ana
    And the cancelled meeting stays in the conversation history

  Scenario: A conversation takes no more proposals after three meetings fell through
    Given 3 meetings of the conversation were cancelled
    When Bruno proposes a new meeting
    Then the proposal is refused because the conversation reached its limit
