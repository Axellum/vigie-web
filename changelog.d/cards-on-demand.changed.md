- The home map and "Near me" load lighter: the code of the cards that are closed when the page opens (a town, a spot, a beach,
  a ski area, the wind's legend, the details of an alert or a fire, the tide of a point, the place here, the cards of a
  place) is loaded when the pointer reaches a town or the list of alerts, or when the card opens, with the card's data asked
  at the same time. About 52 kB (Brotli) less JavaScript on the home page, 32 kB on "Near me" without a place; a card that
  cannot load says so and offers to try again.
