import unittest


def project(car, pole, forward, stop_distance):
    dx, dz = car[0] - pole[0], car[1] - pole[1]
    fx, fz = forward
    ahead = -(dx * fx + dz * fz)
    out = [car[0], car[1]]
    if ahead < stop_distance:
        correction = ahead - stop_distance
        out[0] += fx * correction
        out[1] += fz * correction
    return ahead, tuple(out)


class StopLineProjectionTests(unittest.TestCase):
    def test_northbound_recedes_from_north_pole_to_south_stopline(self):
        ahead, p = project((0, -2), (0, 0), (0, 1), 4)
        self.assertEqual(ahead, 2)
        self.assertEqual(p, (0, -4))

    def test_southbound_recedes_from_south_pole_to_north_stopline(self):
        ahead, p = project((0, 2), (0, 0), (0, -1), 4)
        self.assertEqual(ahead, 2)
        self.assertEqual(p, (0, 4))

    def test_vehicle_behind_queue_position_is_not_pulled_forward(self):
        ahead, p = project((0, -10), (0, 0), (0, 1), 4)
        self.assertEqual(ahead, 10)
        self.assertEqual(p, (0, -10))

    def test_vehicle_just_past_queue_position_is_clamped_back(self):
        ahead, p = project((0, -3.8), (0, 0), (0, 1), 4)
        self.assertAlmostEqual(ahead, 3.8)
        self.assertAlmostEqual(p[1], -4.0)


if __name__ == '__main__':
    unittest.main(verbosity=2)
