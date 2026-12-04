import math
import unittest

BRAKE = 16.0

def eased_ahead(ahead, target):
    gap = ahead - target
    if gap <= 0:
        return target
    if gap >= BRAKE:
        return ahead
    u = gap / BRAKE
    return target + BRAKE * (2*u*u-u*u*u)

def world_z_from_ahead(pole_z, forward_z, ahead):
    # ahead = -(car-pole) dot forward; one-axis test
    return pole_z - forward_z*ahead

def project_z(car_z,pole_z,forward_z,target):
    a=-(car_z-pole_z)*forward_z
    ma=eased_ahead(a,target)
    return a,world_z_from_ahead(pole_z,forward_z,ma)

class StopQueueTests(unittest.TestCase):
    def test_northbound_south_of_stopline_stays_before_pole(self):
        # 北向 +Z；灯杆在 z=100；目标前 4 格 => z=96
        a,z=project_z(97,100,1,4)
        self.assertAlmostEqual(a,3)
        self.assertAlmostEqual(z,96)
        self.assertLess(z,100)
    def test_southbound_north_of_stopline_stays_before_pole(self):
        # 南向 -Z；灯杆在 z=100；目标在北侧 z=104
        a,z=project_z(103,100,-1,4)
        self.assertAlmostEqual(a,3)
        self.assertAlmostEqual(z,104)
        self.assertGreater(z,100)
    def test_braking_mapping_continuous_and_monotonic(self):
        vals=[eased_ahead(a,4) for a in [4,4.1,5,8,12,19.9,20]]
        self.assertTrue(all(vals[i] <= vals[i+1] for i in range(len(vals)-1)))
        self.assertAlmostEqual(eased_ahead(4,4),4)
        self.assertAlmostEqual(eased_ahead(20,4),20)
        # 进入刹车区后 mapped ahead <= 原 ahead：沿 forward 平滑推进，速度低于时间轨迹；
        # mapped ahead 始终 >= target，因此车辆不会越过队列停止位。
        for a in [4.1,5,8,12,19.9]:
            m=eased_ahead(a,4)
            self.assertLessEqual(m,a)
            self.assertGreaterEqual(m,4.0)
        # 进刹车区后，随着真实 ahead 减小，映射位置也连续向队列位推进
        vals2=[eased_ahead(a,4) for a in [20,16,12,8,4]]
        self.assertTrue(all(vals2[i] >= vals2[i+1] for i in range(len(vals2)-1)))
    def test_queue_targets_respect_previous_car_headway(self):
        front_target=4.0
        front_length=4.5
        gap=1.8
        rear_target=front_target+front_length+gap
        self.assertAlmostEqual(rear_target,10.3)
        # 刹车区入口保持原位置；进入刹车区，映射不得比原位置更靠前
        a=rear_target+BRAKE
        self.assertAlmostEqual(eased_ahead(a,rear_target),a)
        for a in (rear_target+12, rear_target+8, rear_target+2):
            mapped=eased_ahead(a,rear_target)
            self.assertLessEqual(mapped,a)
            self.assertGreaterEqual(mapped,rear_target)
        # 若车已经越过队列位（ahead=9），硬夹回 target=10.3
        self.assertAlmostEqual(eased_ahead(9.0,rear_target),rear_target)
        # 前后目标位始终按车长 + 安全间距递增
        self.assertAlmostEqual(rear_target-front_target, front_length+gap)
        # 连续三辆车分配出的车位严格递增，不会同点叠放
        truck_headway=7.0+1.8
        third_target=rear_target+truck_headway
        self.assertGreater(third_target,rear_target)
        self.assertAlmostEqual(third_target-rear_target,truck_headway)

if __name__=='__main__':
    unittest.main(verbosity=2)
