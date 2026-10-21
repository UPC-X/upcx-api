@Communication
Feature: Notifications and exact unread badges
  Students receive one inbox alert for the other participant's action. Chat messages have their own unread count,
  and retrying a message after a connection problem does not duplicate it.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Ana published a listing delivered at the "Monterrico" campus
    And Bruno contacted Ana about the listing

  Scenario: A proposal notifies its counterpart but not its author
    Given Bruno proposed to meet tomorrow at 14:30
    Then Ana receives an inbox alert "deal_proposed" from Bruno
    And Bruno has no inbox alerts

  @US35
  Scenario: The counterpart can read the cancellation notice
    Given Bruno and Ana accepted a meeting
    When Ana cancels the meeting because "Cruce de horario sintético"
    Then Bruno receives an inbox alert "deal_cancelled" from Ana
    When Bruno marks that inbox alert as read
    Then that inbox alert is no longer in Bruno's unread results

  @US30
  Scenario: A retry sends one message and creates one unread chat item
    When Bruno sends "Mensaje sintético con reintento" using a retry key
    And Bruno retries that same chat message
    Then Ana has 1 unread chat message in 1 conversation
    And Ana has no inbox alerts
    And the conversation contains one copy of the retried message

  Scenario: Reading a conversation clears its chat badge
    When Bruno sends "Mensaje sintético para leer" using a retry key
    Then Ana has 1 unread chat message in 1 conversation
    When Ana marks the current conversation as read
    Then Ana has 0 unread chat messages in 0 conversations
