# Colonies at War 0.4.2 (unreleased)

The wagon keeps to the road. Nothing else changes: the looks, the speeds, the guards and the researches are as in 0.4.1, and worlds from 0.4.1, 0.4.0 and 0.3.0 load as they were (no new saved value).

## The wagon follows the animals' trail

- **It takes the corners the animals took.** In 0.4.1 the wagon hung a fixed distance behind the middle of its animals and cut the inside of every turn, so it slid through walls and corners. Now it remembers the path the animals walked (kept in memory only, a point every quarter block, never longer than it needs to be) and stands on it, as far behind them as before, turned along it. A wagon made after a restart starts a new trail; until the trail is as long as the wagon's link it behaves as it did.
- **Where it does not fit it vanishes in a puff of dust.** Every look and level has a box taken from its model. Where the wagon would stand in a wall, a beam, a low roof or a tight corner it is hidden before it is drawn there, in a puff of dust of the block under its wheels, and goes on along the trail unseen. It comes back, in another puff, once its box is clear and the ground under it is solid for half a second. Half blocks, stairs and carpets are rolled over, and a wagon that only touches a wall is not stopped.
- **The Mantle wagon too.** Its eyes, tentacles, wheels and glow vanish and come back with it as one piece, none left behind, and it sends no particles while it is gone.
- **An animal brought to heel lands on a free spot.** An animal that lags past seven blocks is put where it always was, behind the carter, if there is room for it and ground under it; if not, on the nearest free spot round that place within a few blocks that the carter can see, behind him first and then beside him. If there is none it is left to walk. Never into a wall, never behind one, never on a roof.
