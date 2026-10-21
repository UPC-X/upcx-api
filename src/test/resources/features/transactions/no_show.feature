@US39
Feature: Reporting a no-show
  A student who went to the agreed meeting point records that the other student did not come. The record is a
  declaration on the other student's profile, not a sanction.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Ana published a listing delivered at the "San Isidro" campus
    And Bruno contacted Ana about the listing
    And Bruno and Ana accepted a meeting

  Scenario: The waiting time passed without the other student
    Given the waiting time after the meeting is over
    When Bruno reports that Ana did not show up
    Then the deal is "no_show"
    And the listing is available again
    And Ana's public profile shows 1 no-show declaration

  Scenario: The agreed time has not come yet
    When Bruno reports that Ana did not show up
    Then the report is refused until the waiting time is over
    And the deal is "agreed"
    And Ana's public profile shows 0 no-show declarations
