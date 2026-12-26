use std::collections::VecDeque;

const KEPT: usize = 12;
const ENOUGH: usize = 5;
const WOBBLE: i64 = 1;

#[derive(Clone, Debug, Default)]
pub struct Clock {
    ticks: i64,
    gaps: VecDeque<i64>,
    steady: i64,
}

impl Clock {
    pub fn owed(&mut self, tick: u32, lag: usize, beats: Option<u8>) -> i64 {
        let Some(beats) = beats else {
            *self = Clock::default();
            return 0;
        };
        self.ticks += beats as i64;
        let gap = tick as i64 - lag as i64 - self.ticks;
        if beats > 0 {
            self.gaps.push_back(gap);
            if self.gaps.len() > KEPT {
                self.gaps.pop_front();
            }
            self.settle(gap);
        }
        if self.gaps.len() < ENOUGH {
            return 0;
        }
        (gap - self.steady).clamp(-WOBBLE, WOBBLE).max(1 - lag as i64)
    }

    fn settle(&mut self, gap: i64) {
        if self.gaps.len() < ENOUGH {
            self.steady = gap;
            return;
        }
        let mut sorted: Vec<i64> = self.gaps.iter().copied().collect();
        sorted.sort_unstable();
        let third = sorted.len() / 3;
        self.steady = self.steady.clamp(sorted[third], sorted[sorted.len() - 1 - third]);
    }
}

#[cfg(test)]
mod tests {
    use super::Clock;

    #[test]
    fn un_client_saccade_doit_les_ticks_qu_il_a_sautes() {
        let mut c = Clock::default();
        for t in 0..20 {
            assert_eq!(c.owed(100 + t, 4, Some(1)), 0);
        }
        assert_eq!(c.owed(120, 5, Some(0)), 0);
        assert_eq!(c.owed(121, 4, Some(2)), 0);
        assert_eq!(c.owed(122, 3, Some(1)), 1);
        assert_eq!(c.owed(123, 4, Some(0)), 1);
        assert_eq!(c.owed(124, 4, Some(2)), 0);
        assert_eq!(c.owed(125, 5, Some(1)), -1);
        assert_eq!(c.owed(126, 4, Some(1)), 0);
    }

    #[test]
    fn un_vrai_changement_de_retard_est_suivi() {
        let mut c = Clock::default();
        for t in 0..20 {
            c.owed(100 + t, 4, Some(1));
        }
        c.owed(120, 4, Some(0));
        let last = (121..140).map(|t| c.owed(t, 4, Some(1))).last();
        assert_eq!(last, Some(0));
        c.owed(140, 9, None);
        assert_eq!(c.owed(141, 7, Some(1)), 0);
    }
}
